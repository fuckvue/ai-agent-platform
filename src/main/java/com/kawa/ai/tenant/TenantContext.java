package com.kawa.ai.tenant;

/**
 * 当前请求的租户上下文（ThreadLocal）。
 *
 * <p>由 {@link TenantFilter} 从请求头 X-Tenant-Id 解析后写入，请求结束时清理。
 */
public final class TenantContext {

    public static final String DEFAULT_TENANT = "default";
    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void set(String tenantId) {
        HOLDER.set(tenantId == null || tenantId.trim().isEmpty() ? DEFAULT_TENANT : tenantId.trim());
    }

    public static String get() {
        String t = HOLDER.get();
        return t == null || t.isEmpty() ? DEFAULT_TENANT : t;
    }

    /** Current transport identity, used to bind long-lived MCP sessions. */
    public static String requestIdentity() {
        com.kawa.ai.auth.AuthUser user = com.kawa.ai.auth.AuthContext.get();
        return get() + ":" + (user == null ? "anonymous" : user.getUserId());
    }

    public static void clear() {
        HOLDER.remove();
    }
}
