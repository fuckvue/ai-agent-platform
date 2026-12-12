package com.kawa.ai.tenant;

import com.kawa.ai.auth.AuthContext;
import com.kawa.ai.auth.AuthUser;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * 从请求头 X-Tenant-Id 解析租户，写入 {@link TenantContext}，请求结束清理。
 *
 * <p>不传进入公共 default；其它租户必须校验登录用户的成员关系。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 19)
public class TenantFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Tenant-Id";

    private final TenantRepository tenants;

    public TenantFilter(TenantRepository tenants) {
        this.tenants = tenants;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String tenant = request.getHeader(HEADER);
        if (tenant == null || tenant.trim().isEmpty()) {
            tenant = TenantContext.DEFAULT_TENANT;
        }
        tenant = tenant.trim();
        if (!tenant.matches("[a-z0-9][a-z0-9_-]{0,63}")) {
            deny(response, 400);
            return;
        }
        if (!TenantContext.DEFAULT_TENANT.equals(tenant)) {
            AuthUser user = AuthContext.get();
            if (user == null || !tenants.isMember(tenant, user.getUserId())) {
                deny(response, 403);
                return;
            }
        }
        if (AuthContext.get() != null || !TenantContext.DEFAULT_TENANT.equals(tenant)) response.setHeader("Cache-Control", "private, no-store");
        response.addHeader("Vary", HEADER);
        TenantContext.set(tenant);
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
    private static void deny(HttpServletResponse response, int status) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":" + status + ",\"msg\":\"租户不可用\",\"data\":null}");
    }
}
