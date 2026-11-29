package com.kawa.ai.agent;

import com.kawa.ai.config.AiProperties;
import com.kawa.ai.tenant.TenantContext;
import com.kawa.ai.llm.LlmMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 会话记忆：按 sessionId 存最近几轮问答。
 *
 * <p>存储由 {@link SessionStore} 决定——本机 Redis 可用就用 Redis（多实例共享），
 * 否则回落到数据库表。只保留 user/assistant 文本，不回放 tool 消息，
 * 避免把上一轮的 tool_call_id 带进来导致接口报错。
 */
@Slf4j
@Component
public class ConversationMemory {

    private final int maxMessages;
    private final boolean persist;
    private final SessionStore store;

    public ConversationMemory(AiProperties props, SessionStore store) {
        this.maxMessages = Math.max(2, props.getAgent().getMaxHistoryMessages());
        this.persist = props.getAgent().isPersistSession();
        this.store = store;
        if (persist) {
            try {
                int purged = store.purge(props.getAgent().getSessionTtlDays());
                log.info("会话持久化：{}，保留 {} 天，启动清理 {} 条",
                        store.name(), props.getAgent().getSessionTtlDays(), purged);
            } catch (Exception e) {
                log.warn("清理过期会话失败: {}", e.getMessage());
            }
        } else {
            log.info("会话持久化关闭，记忆仅本次进程有效");
        }
    }

    public List<LlmMessage> get(String sessionId) {
        if (!persist) {
            return new ArrayList<>();
        }
        try {
            return store.get(TenantContext.get(), normalize(sessionId), maxMessages);
        } catch (Exception e) {
            log.warn("读取会话失败，按空会话处理: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    public void append(String sessionId, String question, String answer) {
        if (!persist) {
            return;
        }
        String sid = normalize(sessionId);
        try {
            store.append(TenantContext.get(), sid, "user", question);
            if (answer != null && !answer.isEmpty()) {
                store.append(TenantContext.get(), sid, "assistant", answer);
            }
            store.trim(TenantContext.get(), sid, maxMessages);
        } catch (Exception e) {
            log.warn("写入会话失败（不影响本次回答）: {}", e.getMessage());
        }
    }

    public void clear(String sessionId) {
        if (!persist) {
            return;
        }
        try {
            store.clear(TenantContext.get(), normalize(sessionId));
        } catch (Exception e) {
            log.warn("清空会话失败: {}", e.getMessage());
        }
    }

    public int sessionCount() {
        if (!persist) {
            return 0;
        }
        try {
            return store.count(TenantContext.get());
        } catch (Exception e) {
            return 0;
        }
    }

    public List<Map<String, Object>> listSessions(int limit) {
        if (!persist) {
            return new ArrayList<>();
        }
        try {
            return store.list(TenantContext.get(), limit);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public String storeName() {
        return persist ? store.name() : "none";
    }

    private static String normalize(String sessionId) {
        return sessionId == null || sessionId.trim().isEmpty() ? "anonymous" : sessionId.trim();
    }
}
