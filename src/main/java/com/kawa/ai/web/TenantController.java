package com.kawa.ai.web;

import com.kawa.ai.tenant.TenantContext;
import com.kawa.ai.tenant.TenantRepository;
import com.kawa.ai.utils.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 租户信息：当前请求的租户 + 全部租户配置。
 */
@RestController
@RequestMapping("/ai")
public class TenantController {

    private final TenantRepository tenants;

    public TenantController(TenantRepository tenants) {
        this.tenants = tenants;
    }

    @GetMapping("/tenants")
    public R<Map<String, Object>> list() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("current", TenantContext.get());
        com.kawa.ai.auth.AuthUser user = com.kawa.ai.auth.AuthContext.get();
        List<Map<String, Object>> available = new java.util.ArrayList<>();
        for (Map<String, Object> tenant : tenants.list()) {
            String id = String.valueOf(tenant.get("tenantId"));
            if (TenantContext.DEFAULT_TENANT.equals(id) || (user != null && tenants.isMember(id, user.getUserId()))) {
                available.add(tenant);
            }
        }
        m.put("tenants", available);
        return R.ok(m);
    }

    @GetMapping("/tenant/current")
    public R<Map<String, Object>> current() {
        Map<String, Object> m = new LinkedHashMap<>(tenants.find(TenantContext.get()));
        m.putIfAbsent("tenantId", TenantContext.get());
        return R.ok(m);
    }
}
