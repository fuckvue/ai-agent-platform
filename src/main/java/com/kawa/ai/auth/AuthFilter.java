package com.kawa.ai.auth;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * 从 Cookie 或请求头里取登录会话，写进 {@link AuthContext}，请求结束清理。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 15)
public class AuthFilter extends OncePerRequestFilter {

    public static final String COOKIE = "ai_auth";
    public static final String HEADER = "X-Auth-Token";

    private final AuthService authService;

    public AuthFilter(AuthService authService) {
        this.authService = authService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
            throws ServletException, IOException {
        String token = req.getHeader(HEADER);
        if (token == null || token.isEmpty()) {
            Cookie[] cookies = req.getCookies();
            if (cookies != null) {
                for (Cookie c : cookies) {
                    if (COOKIE.equals(c.getName())) {
                        token = c.getValue();
                        break;
                    }
                }
            }
        }
        try {
            if (token != null && !token.isEmpty()) {
                AuthUser user = authService.current(token);
                if (user != null) {
                    AuthContext.set(user);
                }
            }
            chain.doFilter(req, resp);
        } finally {
            AuthContext.clear();
        }
    }
}
