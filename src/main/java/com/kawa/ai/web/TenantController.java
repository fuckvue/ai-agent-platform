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
        m.put("tenants", tenants.list());
        return R.ok(m);
    }

    @GetMapping("/tenant/current")
    public R<Map<String, Object>> current() {
        Map<String, Object> m = new LinkedHashMap<>(tenants.find(TenantContext.get()));
        m.putIfAbsent("tenantId", TenantContext.get());
        return R.ok(m);
    }
}
