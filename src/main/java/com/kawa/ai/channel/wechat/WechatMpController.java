package com.kawa.ai.channel.wechat;

import com.kawa.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 公众号消息入口。
 *
 * <p>GET  ：服务器配置校验（原样返回 echostr）
 * <p>POST ：收消息 → 立刻回空串（微信要求 5s 内）→ 后台跑 Agent → 客服消息推送答案
 *
 * <p>本地验证用 /wechat/mp/last 看异步推送出来的内容。
 */
@Slf4j
@RestController
@RequestMapping("/wechat/mp")
public class WechatMpController {

    private final AiProperties props;
    private final WechatMessageService service;

    public WechatMpController(AiProperties props, WechatMessageService service) {
        this.props = props;
        this.service = service;
    }

    /** 微信服务器配置校验 */
    @GetMapping(produces = MediaType.TEXT_PLAIN_VALUE)
    public String verify(@RequestParam(required = false) String signature,
                         @RequestParam(required = false) String timestamp,
                         @RequestParam(required = false) String nonce,
                         @RequestParam(required = false) String echostr) {
        String token = props.getWechat().getToken();
        boolean ok = WechatCrypto.check(token, signature, timestamp, nonce);
        log.info("公众号接入校验 signature={} 结果={}", signature, ok);
        return ok ? echostr : "invalid signature";
    }

    /** 收消息：5 秒内必须返回，答案异步推 */
    @PostMapping(produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> receive(@RequestParam(required = false) String signature,
                                          @RequestParam(required = false) String timestamp,
                                          @RequestParam(required = false) String nonce,
                                          @RequestBody(required = false) String body) {
        long begin = System.currentTimeMillis();
        if (!WechatCrypto.check(props.getWechat().getToken(), signature, timestamp, nonce)) {
            log.warn("公众号消息签名不通过，忽略");
            return ResponseEntity.ok("");
        }
        Map<String, String> msg = WechatXml.parse(body);
        String type = msg.getOrDefault("MsgType", "");
        String openid = msg.getOrDefault("FromUserName", "");
        String content = msg.get("Content");
        String msgId = msg.get("MsgId");

        if (!"text".equalsIgnoreCase(type)) {
            log.info("非文本消息已忽略 type={} openid={}", type, openid);
            return ResponseEntity.ok("");
        }
        String result = service.accept(openid, content, msgId);
        log.info("公众号消息已受理 openid={} msgId={} 状态={} 入口耗时={}ms",
                openid, msgId, result, System.currentTimeMillis() - begin);
        // 空串 = 不做被动回复，答案走客服消息
        return ResponseEntity.ok("");
    }

    /** 本地验证：看某个用户最后一次被推送的内容 */
    @GetMapping(value = "/last", produces = MediaType.TEXT_PLAIN_VALUE)
    public String last(@RequestParam String openid) {
        String reply = service.lastReply(openid);
        return reply == null ? "（还没有回复）" : reply;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> m = service.status();
        m.put("verifyUrl", "/wechat/mp");
        m.put("token", props.getWechat().getToken());
        return m;
    }
}
