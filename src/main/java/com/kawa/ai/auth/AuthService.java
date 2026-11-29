package com.kawa.ai.auth;

import com.kawa.ai.trip.TripApiClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 登录校验：交给 trip 的 /users/user/login（账号在 trip_user 表里）。
 *
 * <p>只有校验通过的用户才能拿到会话 token，之后才允许调用旅游业务的增删改查审。
 */
@Slf4j
@Service
public class AuthService {

    private final TripApiClient tripClient;
    private final AuthStore store;

    public AuthService(TripApiClient tripClient, AuthStore store) {
        this.tripClient = tripClient;
        this.store = store;
    }

    /** 失败返回 null，原因由调用方给文案 */
    public AuthUser login(String username, String password) {
        if (username == null || username.trim().isEmpty() || password == null || password.isEmpty()) {
            return null;
        }
        Map<String, Object> result = tripClient.login(username.trim(), password);
        if (result == null) {
            return null;
        }
        String tripToken = String.valueOf(result.get("token"));
        Object userObj = result.get("user");
        if (tripToken == null || tripToken.isEmpty() || !(userObj instanceof Map)) {
            return null;
        }
        Map<?, ?> u = (Map<?, ?>) userObj;
        Long userId = u.get("id") instanceof Number ? ((Number) u.get("id")).longValue() : null;
        String nickname = u.get("nickname") == null ? username : String.valueOf(u.get("nickname"));
        String phone = u.get("phone") == null ? "" : String.valueOf(u.get("phone"));
        Integer level = u.get("level") instanceof Number ? ((Number) u.get("level")).intValue() : 0;
        String role = roleOf(level);
        AuthUser user = store.create(userId, nickname, phone, tripToken, level, role);
        log.info("用户登录成功 username={} nickname={} level={} role={}", username, nickname, level, role);
        return user;
    }

    public AuthUser current(String token) {
        return store.get(token);
    }

    /**
     * 角色映射（按业务约定）：
     * level >= 1000 → admin：完全权限
     * level >= 11   → operator：审核 / 评论 / 新增 / 删除
     * 其它          → viewer：只读
     */
    public static String roleOf(Integer level) {
        if (level == null) {
            return "viewer";
        }
        if (level >= 1000) {
            return "admin";
        }
        if (level >= 11) {
            return "operator";
        }
        return "viewer";
    }

    public void logout(String token) {
        store.remove(token);
    }
}
