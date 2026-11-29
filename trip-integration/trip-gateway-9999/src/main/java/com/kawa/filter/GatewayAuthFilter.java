package com.kawa.filter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 网关统一鉴权：把「谁能调哪些写接口」收敛到一处。
 *
 * <p>做法：命中受保护路径时，用请求里的 token 去用户服务换当前用户（带 30 秒本地缓存），
 * 再按 level 判断能否放行。业务服务里的 {@code AdminGuard} 作为第二道防线保留。
 *
 * <p>规则（路径 + 方法 → 最低 level）：
 * <ul>
 *   <li>审核/删除游记、改删攻略、删评论 → 运营（≥11）</li>
 *   <li>轮播图增删改、用户管理、ES 初始化 → 管理员（≥1000）</li>
 *   <li>其余接口不拦（读取类、登录注册、前台浏览）</li>
 * </ul>
 */
@Component
public class GatewayAuthFilter implements GlobalFilter, Ordered {

    /** 20 秒缓存，避免每个请求都打用户服务 */
    private static final long CACHE_MS = 20_000;

    private final Map<String, CacheEntry> tokenCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final WebClient client = WebClient.builder().build();
    private final ObjectMapper mapper = new ObjectMapper();

    /** 用户服务地址：容器内是 http://trip-user:8010，本机是 http://127.0.0.1:8010 */
    @Value("${trip.auth.user-url:http://trip-user:8010}")
    private String userUrl;

    private static class CacheEntry {
        final Integer level;
        final long expireAt;

        CacheEntry(Integer level, long expireAt) {
            this.level = level;
            this.expireAt = expireAt;
        }
    }

    private static class Rule {
        final String method;
        final String prefix;
        final int minLevel;

        Rule(String method, String prefix, int minLevel) {
            this.method = method;
            this.prefix = prefix;
            this.minLevel = minLevel;
        }
    }

    /** 受保护规则：前缀匹配 */
    private static final Rule[] RULES = new Rule[]{
            new Rule("POST", "/article/travels/audit", 11),
            new Rule("POST", "/article/travels/delete", 11),
            new Rule("POST", "/article/strategies/update", 11),
            new Rule("POST", "/article/strategies/delete", 11),
            new Rule("POST", "/article/banners", 1000),
            new Rule("POST", "/users/user/admin", 1000),
            new Rule("POST", "/comment/mgr/comments/strategy/delete", 11),
            new Rule("POST", "/comment/mgr/comments/travel/delete", 11),
            new Rule("POST", "/search/dataInit", 1000),
            new Rule("GET", "/search/init", 1000)
    };

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();
        String method = request.getMethodValue();

        Rule rule = match(path, method);
        if (rule == null) {
            return chain.filter(exchange);
        }

        String token = request.getHeaders().getFirst("token");
        if (token == null || token.isEmpty() || "token".equals(token)) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, 401, "未登录");
        }

        return levelOf(token).flatMap(level -> {
            if (level == null) {
                return reject(exchange, HttpStatus.UNAUTHORIZED, 401, "登录已失效，请重新登录");
            }
            if (level < rule.minLevel) {
                String need = rule.minLevel >= 1000 ? "管理员" : "运营";
                return reject(exchange, HttpStatus.FORBIDDEN, 403, "权限不足：需要" + need);
            }
            return chain.filter(exchange);
        });
    }

    private Rule match(String path, String method) {
        for (Rule r : RULES) {
            if (r.method.equalsIgnoreCase(method) && path.startsWith(r.prefix)) {
                return r;
            }
        }
        return null;
    }

    private Mono<Integer> levelOf(String token) {
        CacheEntry cached = tokenCache.get(token);
        long now = System.currentTimeMillis();
        if (cached != null && cached.expireAt > now) {
            return Mono.justOrEmpty(cached.level);
        }
        return client.get()
                .uri(userUrl + "/user/profile")
                .header("token", token)
                .retrieve()
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(3))
                .onErrorReturn("")
                .map(body -> {
                    try {
                        JsonNode node = mapper.readTree(body);
                        if (node.path("code").asInt() != 200) {
                            return -1;
                        }
                        int level = node.path("data").path("level").asInt(0);
                        tokenCache.put(token, new CacheEntry(level, now + CACHE_MS));
                        return level;
                    } catch (Exception e) {
                        return -1;
                    }
                })
                .map(v -> v < 0 ? null : v);
    }

    private Mono<Void> reject(ServerWebExchange exchange, HttpStatus status, int code, String msg) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"code\":" + code + ",\"msg\":\"" + msg + "\",\"data\":null}";
        DataBuffer buffer = exchange.getResponse().bufferFactory()
                .wrap(body.getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
