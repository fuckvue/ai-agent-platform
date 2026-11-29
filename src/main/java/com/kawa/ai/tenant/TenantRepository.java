package com.kawa.ai.tenant;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * 租户配置：每个租户可以限制「最高角色」和「能不能调写操作」。
 *
 * <p>企业里常见：A 部门只给查、B 部门能给下发权限。
 */
@Slf4j
@Repository
public class TenantRepository {

    private final JdbcTemplate jdbc;

    public TenantRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isMember(String tenantId, Long userId) {
        return userId != null && jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_tenant_member WHERE tenant_id=? AND user_id=?",
                Integer.class, tenantId, userId) > 0;
    }

    public boolean exists(String tenantId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM ai_tenant WHERE tenant_id = ?", Integer.class, tenantId);
        return n != null && n > 0;
    }

    public Map<String, Object> find(String tenantId) {
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT tenant_id AS \"tenantId\", name, max_role AS \"maxRole\", write_enabled AS \"writeEnabled\","
                        + " created_at AS \"createdAt\" FROM ai_tenant WHERE tenant_id = ?", tenantId);
        return list.isEmpty() ? java.util.Collections.emptyMap() : list.get(0);
    }

    public List<Map<String, Object>> list() {
        return jdbc.queryForList("SELECT tenant_id AS \"tenantId\", name, max_role AS \"maxRole\","
                + " write_enabled AS \"writeEnabled\" FROM ai_tenant ORDER BY tenant_id");
    }

    public boolean writeEnabled(String tenantId) {
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT write_enabled FROM ai_tenant WHERE tenant_id = ?", tenantId);
        if (list.isEmpty()) {
            return false;
        }
        Object v = list.get(0).values().iterator().next();
        if (v == null) {
            return false;
        }
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        return !"0".equals(String.valueOf(v));
    }

    public String maxRole(String tenantId) {
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT max_role FROM ai_tenant WHERE tenant_id = ?", tenantId);
        if (list.isEmpty() || list.get(0).values().iterator().next() == null) {
            return "viewer";
        }
        return String.valueOf(list.get(0).values().iterator().next());
    }
}
