package com.kawa.ai.demo;

import com.kawa.ai.config.AiProperties;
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
 * 演示模式入口：校验访问码并下发 Cookie，之后前端请求自动带上。
 */
@RestController
@RequestMapping("/ai/demo")
public class DemoController {

    private final AiProperties props;

    public DemoController(AiProperties props) {
        this.props = props;
    }

    @GetMapping("/status")
    public R<Map<String, Object>> status() {
        AiProperties.Demo d = props.getDemo();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", d.isEnabled());
        m.put("requireCode", d.isEnabled() && d.getAccessCode() != null && !d.getAccessCode().isEmpty());
        m.put("dailyLimitPerIp", d.getDailyLimitPerIp());
        return R.ok(m);
    }

    @PostMapping("/login")
    public ResponseEntity<String> login(@RequestParam String code) {
        AiProperties.Demo d = props.getDemo();
        if (!d.isEnabled()) {
            return ResponseEntity.ok("{\"code\":200,\"msg\":\"演示模式未开启\",\"data\":null}");
        }
        if (d.getAccessCode() != null && !d.getAccessCode().isEmpty() && !d.getAccessCode().equals(code)) {
            return ResponseEntity.status(401)
                    .body("{\"code\":401,\"msg\":\"访问码不对\",\"data\":null}");
        }
        ResponseCookie cookie = ResponseCookie.from("demo_code", code)
                .path("/").maxAge(Duration.ofDays(7)).httpOnly(true).sameSite("Lax").build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body("{\"code\":200,\"msg\":\"ok\",\"data\":null}");
    }
}
