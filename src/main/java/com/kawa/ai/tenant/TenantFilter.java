package com.kawa.ai.tenant;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

/**
 * 从请求头 X-Tenant-Id 解析租户，写入 {@link TenantContext}，请求结束清理。
 *
 * <p>不传就是 default 租户；传了但不存在的租户直接 400，避免数据串到未知空间。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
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
        // 只校验 /ai 下的业务接口，健康检查等放行
        if (request.getRequestURI().startsWith("/ai") && !tenants.exists(tenant)) {
            response.setStatus(400);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":501,\"msg\":\"未知租户: " + tenant + "\",\"data\":null}");
            return;
        }
        TenantContext.set(tenant);
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}
