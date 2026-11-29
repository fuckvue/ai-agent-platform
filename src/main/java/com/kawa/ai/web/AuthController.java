package com.kawa.ai.web;

import com.kawa.ai.auth.AuthContext;
import com.kawa.ai.auth.AuthService;
import com.kawa.ai.auth.AuthUser;
import com.kawa.ai.utils.R;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 登录接口：账号密码交给 trip 的 /users/user/login 校验（trip_user 表）。
 *
 * <p>登录成功后下发 ai_auth Cookie，后续同源请求自动带上，前端无需改代码。
 */
@RestController
@RequestMapping("/ai/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<String> login(@RequestParam String username, @RequestParam String password) {
        AuthUser user;
        try {
            user = authService.login(username, password);
        } catch (com.kawa.ai.trip.TripOfflineException offline) {
            // 前端据此提示「服务器离线，先去 Docker 启动」
            return ResponseEntity.status(503)
                    .body("{\"code\":503,\"msg\":\"服务器离线，请先启动 Docker 服务（docker compose up -d）\",\"data\":null}");
        }
        if (user == null) {
            return ResponseEntity.status(401)
                    .body("{\"code\":401,\"msg\":\"账号或密码错误\",\"data\":null}");
        }
        ResponseCookie cookie = ResponseCookie.from("ai_auth", user.getToken())
                .path("/").maxAge(Duration.ofDays(7)).httpOnly(true).sameSite("Lax").build();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("nickname", user.getNickname());
        data.put("userId", user.getUserId());
        data.put("token", user.getToken());
        data.put("level", user.getLevel());
        data.put("role", user.getRole());
        String body = "{\"code\":200,\"msg\":\"ok\",\"data\":" + toJson(data) + "}";
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie.toString()).body(body);
    }

    /** 当前登录状态；未登录返回 401，前端据此弹登录框 */
    @GetMapping("/me")
    public ResponseEntity<String> me() {
        AuthUser user = AuthContext.get();
        if (user == null) {
            return ResponseEntity.status(401).body("{\"code\":401,\"msg\":\"未登录\",\"data\":null}");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("nickname", user.getNickname());
        data.put("userId", user.getUserId());
        data.put("phone", user.getPhone());
        data.put("level", user.getLevel());
        data.put("role", user.getRole());
        return ResponseEntity.ok("{\"code\":200,\"msg\":\"ok\",\"data\":" + toJson(data) + "}");
    }

    @PostMapping("/logout")
    public ResponseEntity<String> logout() {
        AuthUser user = AuthContext.get();
        if (user != null) {
            authService.logout(user.getToken());
        }
        ResponseCookie cookie = ResponseCookie.from("ai_auth", "")
                .path("/").maxAge(Duration.ZERO).httpOnly(true).sameSite("Lax").build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body("{\"code\":200,\"msg\":\"已退出\",\"data\":null}");
    }

    private static String toJson(Map<String, Object> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(e.getKey()).append("\":");
            Object v = e.getValue();
            if (v == null) {
                sb.append("null");
            } else if (v instanceof Number) {
                sb.append(v);
            } else {
                sb.append('"').append(String.valueOf(v).replace("\"", "\\\"")).append('"');
            }
        }
        return sb.append('}').toString();
    }
}
