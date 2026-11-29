package com.kawa.ai.channel.wechat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 微信 access_token 管理 + 客服消息推送。
 *
 * <p>没配 appId/appSecret 时进入「模拟模式」：只打日志、把内容记进内存，
 * 方便本地不接真微信也能验证异步链路。
 */
@Slf4j
@Component
public class WechatAccessToken {

    private static final String TOKEN_URL =
            "https://api.weixin.qq.com/cgi-bin/token?grant_type=client_credential&appid=%s&secret=%s";
    private static final String SEND_URL =
            "https://api.weixin.qq.com/cgi-bin/message/custom/send?access_token=%s";

    private final RestTemplate rest;
    private final ObjectMapper mapper;
    private final AiProperties props;

    private volatile String token;
    private volatile long expireAt;

    public WechatAccessToken(AiProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(3000);
        f.setReadTimeout(8000);
        this.rest = new RestTemplate(f);
    }

    public boolean configured() {
        AiProperties.Wechat w = props.getWechat();
        return w.getAppId() != null && !w.getAppId().isEmpty()
                && w.getAppSecret() != null && !w.getAppSecret().isEmpty();
    }

    /** 拿 access_token，提前 5 分钟刷新 */
    public synchronized String get() {
        if (!configured()) {
            return null;
        }
        if (token != null && System.currentTimeMillis() < expireAt) {
            return token;
        }
        AiProperties.Wechat w = props.getWechat();
        try {
            String url = String.format(TOKEN_URL, w.getAppId(), w.getAppSecret());
            ResponseEntity<String> resp = rest.getForEntity(url, String.class);
            JsonNode n = mapper.readTree(resp.getBody());
            if (n.hasNonNull("access_token")) {
                token = n.get("access_token").asText();
                long ttl = n.path("expires_in").asLong(7200);
                expireAt = System.currentTimeMillis() + (ttl - 300) * 1000;
                log.info("微信 access_token 已刷新，有效期 {}s", ttl);
                return token;
            }
            log.warn("获取 access_token 失败: {}", resp.getBody());
        } catch (Exception e) {
            log.warn("获取 access_token 异常: {}", e.getMessage());
        }
        return null;
    }

    /** 客服消息：给用户推一条文本 */
    public boolean sendText(String openid, String content) {
        String at = get();
        if (at == null) {
            log.info("[模拟推送] to={} content={}", openid, abbreviate(content));
            return false;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("touser", openid);
            body.put("msgtype", "text");
            Map<String, String> text = new LinkedHashMap<>();
            text.put("content", content);
            body.put("text", text);

            HttpHeaders h = new HttpHeaders();
            h.setContentType(MediaType.APPLICATION_JSON);
            ResponseEntity<String> resp = rest.postForEntity(String.format(SEND_URL, at),
                    new HttpEntity<>(mapper.writeValueAsString(body), h), String.class);
            JsonNode n = mapper.readTree(resp.getBody());
            int errcode = n.path("errcode").asInt(0);
            if (errcode == 0) {
                log.info("客服消息已推送 to={}", openid);
                return true;
            }
            log.warn("客服消息推送失败: {}", resp.getBody());
        } catch (Exception e) {
            log.warn("客服消息推送异常: {}", e.getMessage());
        }
        return false;
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        String one = s.replace("\n", " ");
        return one.length() > 120 ? one.substring(0, 120) + "…" : one;
    }
}
