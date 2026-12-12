package com.kawa.ai.channel.wechat;

import com.kawa.ai.agent.AgentAnswer;
import com.kawa.ai.agent.AiAgent;
import com.kawa.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 公众号消息处理：去重 → 异步跑 Agent → 客服消息推送。
 *
 * <p>为什么必须异步：微信要求 5 秒内响应，慢一点就重试，重试 3 次后用户收到「该公众号暂时无法提供服务」。
 * 我们一次问答 4~10 秒，所以入口只做「收下 + 立刻回空」，答案走客服消息接口推回去。
 */
@Slf4j
@Service
public class WechatMessageService {

    private final AiAgent agent;
    private final WechatAccessToken wechat;
    private final AiProperties props;

    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    /** msgId → 处理时间，用于去重（微信会重试 3 次） */
    private final Map<String, Long> seen = new ConcurrentHashMap<>();
    /** 便于本地验证：每个用户最后一次推送内容 */
    private final Map<String, String> lastReply = new ConcurrentHashMap<>();

    public WechatMessageService(AiAgent agent, WechatAccessToken wechat, AiProperties props) {
        this.agent = agent;
        this.wechat = wechat;
        this.props = props;
    }

    /** 入口调用：立即返回，答案异步推 */
    public String accept(String openid, String content, String msgId) {
        if (isDuplicate(msgId)) {
            log.info("重复消息已忽略 msgId={}", msgId);
            return "duplicate";
        }
        String question = content == null ? "" : content.trim();
        if (question.isEmpty()) {
            return "empty";
        }
        String sessionId = "wx:" + openid;

        newReply(openid, "（正在查询…）");
        pool.submit(() -> {
            long begin = System.currentTimeMillis();
            try {
                AgentAnswer answer = agent.chat(sessionId, question);
                String text = answer == null || answer.getAnswer() == null ? "抱歉，没查到结果。" : answer.getAnswer();
                if (text.length() > 1800) {
                    text = text.substring(0, 1800) + "\n…（内容过长已截断）";
                }
                newReply(openid, text);
                boolean pushed = wechat.sendText(openid, text);
                log.info("公众号问答完成 openid={} 耗时={}ms 推送={}", openid,
                        System.currentTimeMillis() - begin, pushed ? "已送达" : "模拟");
            } catch (Exception e) {
                log.warn("公众号问答失败 openid={}: {}", openid, e.getMessage());
                newReply(openid, "抱歉，处理失败了：" + e.getMessage());
                wechat.sendText(openid, "抱歉，处理失败了，请稍后再试。");
            }
        });
        return "accepted";
    }

    public String lastReply(String openid) {
        return lastReply.get(openid);
    }

    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("async", true);
        m.put("threads", 4);
        m.put("dedupeWindowMinutes", 5);
        m.put("seen", seen.size());
        m.put("appIdConfigured", props.getWechat().getAppId() != null && !props.getWechat().getAppId().isEmpty());
        m.put("pushMode", wechat.configured() ? "客服消息接口" : "模拟（未配置 appId/appSecret）");
        return m;
    }

    private void newReply(String openid, String text) {
        lastReply.put(openid, text);
    }

    private boolean isDuplicate(String msgId) {
        if (msgId == null || msgId.isEmpty()) {
            return false;
        }
        long now = System.currentTimeMillis();
        // 顺手清理 5 分钟前的记录
        seen.entrySet().removeIf(e -> now - e.getValue() > 5 * 60 * 1000L);
        Long prev = seen.putIfAbsent(msgId, now);
        return prev != null;
    }

    @PreDestroy
    public void shutdown() {
        pool.shutdown();
    }
}
