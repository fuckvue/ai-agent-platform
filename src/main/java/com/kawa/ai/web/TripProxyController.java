package com.kawa.ai.web;

import com.kawa.ai.trip.TripApiClient;
import com.kawa.ai.utils.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * trip 数据的只读代理：前端不用直连网关，也能把游记列表画成卡片。
 *
 * <p>写操作（评论、审核）仍走对话 → 治理层审批，不在这里开后门。
 */
@RestController
@RequestMapping("/ai/trip")
public class TripProxyController {

    private final TripApiClient client;

    public TripProxyController(TripApiClient client) {
        this.client = client;
    }

    @GetMapping("/travels")
    public R<List<Map<String, Object>>> travels(@RequestParam(defaultValue = "10") int limit) {
        List<Map<String, Object>> all = client.listTravels(Math.max(1, Math.min(limit, 50)));
        com.kawa.ai.auth.AuthUser me = com.kawa.ai.auth.AuthContext.get();
        String role = me == null || me.getRole() == null ? "viewer" : me.getRole();

        // 运营及以上看全部；普通用户只能看自己的
        boolean seeAll = "admin".equals(role) || "operator".equals(role);
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (Map<String, Object> t : all) {
            Object authorId = t.get("authorId");
            boolean mine = me != null && me.getUserId() != null && authorId instanceof Number
                    && ((Number) authorId).longValue() == me.getUserId();
            if (seeAll || mine) {
                t.put("mine", mine);
                out.add(t);
            }
        }
        return R.ok(out);
    }

    /** 当前用户能看到的范围，前端用来显示标题 */
    @GetMapping("/scope")
    public R<Map<String, Object>> scope() {
        com.kawa.ai.auth.AuthUser me = com.kawa.ai.auth.AuthContext.get();
        String role = me == null || me.getRole() == null ? "viewer" : me.getRole();
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        boolean seeAll = "admin".equals(role) || "operator".equals(role);
        m.put("scope", seeAll ? "all" : "mine");
        m.put("nickname", me == null ? null : me.getNickname());
        return R.ok(m);
    }
}
