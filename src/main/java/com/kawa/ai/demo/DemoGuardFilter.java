package com.kawa.ai.demo;

import com.kawa.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 公网演示保护：访问码 + 每 IP 每日限额。
 *
 * <p>开启后：
 * <ul>
 *   <li>除静态资源和 /ai/demo/** 外，所有 /ai 接口都要带访问码（请求头 / Cookie / 参数任一）</li>
 *   <li>每个 IP 每天最多 N 次问答，超了返回 429</li>
 * </ul>
 * 访问码通过 Cookie 下发，前端页面只需一次输入。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class DemoGuardFilter extends OncePerRequestFilter {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final AiProperties props;
    private final StringRedisTemplate redis;
    /** Redis 不可用时的兜底计数 */
    private final Map<String, Integer> memCounter = new ConcurrentHashMap<>();

    public DemoGuardFilter(AiProperties props,
                           org.springframework.beans.factory.ObjectProvider<StringRedisTemplate> redisProvider) {
        this.props = props;
        this.redis = redisProvider.getIfAvailable();
        if (props.getDemo().isEnabled()) {
            log.info("公网演示模式开启：访问码={} 每 IP 每日 {} 次",
                    props.getDemo().getAccessCode(), props.getDemo().getDailyLimitPerIp());
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
            throws ServletException, IOException {
        AiProperties.Demo demo = props.getDemo();
        if (!demo.isEnabled()) {
            chain.doFilter(req, resp);
            return;
        }
        String path = req.getRequestURI();

        // 静态资源与登录接口放行，否则页面打不开
        if (!path.startsWith("/ai") || path.startsWith("/ai/demo")
                || path.equals("/ai") || path.equals("/ai/")
                || path.endsWith(".html") || path.endsWith(".css") || path.endsWith(".js")
                || path.endsWith(".png") || path.endsWith(".ico") || path.endsWith(".svg")
                || path.endsWith(".woff2")) {
            chain.doFilter(req, resp);
            return;
        }

        String ip = clientIp(req);

        // 本机回环地址或 localhost Host 完全放行，兼容 Docker 端口转发导致的来源地址转换
        if (isLoopback(ip) || isLoopback(req.getServerName())) {
            chain.doFilter(req, resp);
            return;
        }

        String expected = demo.getAccessCode();
        if (expected != null && !expected.isEmpty() && !expected.equals(codeOf(req))) {
            writeJson(resp, 401, "{\"code\":401,\"msg\":\"需要访问码\",\"data\":null}");
            return;
        }

        // 局域网只免次数、仍要访问码
        if (isPrivate(ip)) {
            chain.doFilter(req, resp);
            return;
        }

        int limit = Math.max(1, demo.getDailyLimitPerIp());
        int used = incr(ip);
        resp.setHeader("X-Demo-Quota-Used", String.valueOf(used));
        resp.setHeader("X-Demo-Quota-Limit", String.valueOf(limit));
        if (used > limit) {
            writeJson(resp, 429, "{\"code\":429,\"msg\":\"今日体验次数已用完（" + limit + " 次/天），明天再来试试\",\"data\":null}");
            return;
        }
        chain.doFilter(req, resp);
    }

    private static String codeOf(HttpServletRequest req) {
        String h = req.getHeader("X-Access-Code");
        if (h != null && !h.isEmpty()) {
            return h;
        }
        String p = req.getParameter("code");
        if (p != null && !p.isEmpty()) {
            return p;
        }
        Cookie[] cookies = req.getCookies();
        if (cookies != null) {
            for (Cookie c : cookies) {
                if ("demo_code".equals(c.getName())) {
                    return c.getValue();
                }
            }
        }
        return null;
    }

    /** 本机回环 */
    private static boolean isLoopback(String ip) {
        if (ip == null) {
            return false;
        }
        return "127.0.0.1".equals(ip) || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip)
                || "localhost".equalsIgnoreCase(ip);
    }

    /** 内网地址：免次数限制，但仍要访问码 */
    private static boolean isPrivate(String ip) {
        if (ip == null) {
            return false;
        }
        return ip.startsWith("192.168.") || ip.startsWith("10.")
                || ip.matches("172\\.(1[6-9]|2\\d|3[01])\\..*")
                || ip.startsWith("fc") || ip.startsWith("fd");
    }

    private static String clientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isEmpty()) {
            int i = xff.indexOf(',');
            return (i > 0 ? xff.substring(0, i) : xff).trim();
        }
        String real = req.getHeader("CF-Connecting-IP");
        if (real != null && !real.isEmpty()) {
            return real;
        }
        return req.getRemoteAddr();
    }

    private int incr(String ip) {
        String key = "ai:demo:quota:" + LocalDate.now().format(DAY) + ":" + ip;
        if (redis != null) {
            try {
                Long n = redis.opsForValue().increment(key);
                if (n != null && n == 1L) {
                    redis.expire(key, 1, TimeUnit.DAYS);
                }
                return n == null ? 1 : n.intValue();
            } catch (Exception e) {
                log.debug("Redis 计数失败，使用内存计数: {}", e.getMessage());
            }
        }
        return memCounter.merge(key, 1, Integer::sum);
    }

    private static void writeJson(HttpServletResponse resp, int status, String body) throws IOException {
        resp.setStatus(status);
        resp.setContentType("application/json;charset=UTF-8");
        resp.getWriter().write(body);
    }
}
