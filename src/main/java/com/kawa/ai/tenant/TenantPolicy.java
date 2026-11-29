package com.kawa.ai.tenant;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * 租户级策略：把「服务端身份的角色」和「租户允许的最高角色」取交集，再判断能不能写。
 */
@Component
public class TenantPolicy {

    private static final Map<String, Integer> LEVELS = new HashMap<>();

    static {
        LEVELS.put("viewer", 1);
        LEVELS.put("operator", 2);
        LEVELS.put("admin", 3);
    }

    private final TenantRepository tenants;

    public TenantPolicy(TenantRepository tenants) {
        this.tenants = tenants;
    }

    public String chatRole(boolean demo) {
        com.kawa.ai.auth.AuthUser user = com.kawa.ai.auth.AuthContext.get();
        return effectiveRole(TenantContext.get(), demo || user == null ? "viewer" : user.getRole());
    }

    /** 实际生效的角色 = min(用户角色, 租户上限) */
    public String effectiveRole(String tenant, String role) {
        int userLevel = level(role);
        int tenantLevel = level(tenants.maxRole(tenant));
        int min = Math.min(userLevel, tenantLevel);
        for (Map.Entry<String, Integer> e : LEVELS.entrySet()) {
            if (e.getValue() == min) {
                return e.getKey();
            }
        }
        return "viewer";
    }

    /** 租户是否允许调用写操作 */
    public boolean writeAllowed(String tenant) {
        return tenants.writeEnabled(tenant);
    }

    private static int level(String role) {
        return LEVELS.getOrDefault(role == null ? "viewer" : role.trim().toLowerCase(), 1);
    }
}
