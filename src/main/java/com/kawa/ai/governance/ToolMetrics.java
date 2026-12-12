package com.kawa.ai.governance;

import com.kawa.ai.tenant.TenantContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具调用观测：每次执行记一条，用来回答「哪个工具最慢 / 失败最多」。
 *
 * <p>只做轻量落库，写失败不影响主流程。
 */
@Slf4j
@Component
public class ToolMetrics {

    private final JdbcTemplate jdbc;

    public ToolMetrics(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void record(String tool, boolean ok, long costMs, String error) {
        try {
            jdbc.update("INSERT INTO ai_tool_stat(tenant_id, tool, ok, cost_ms, error, created_at)"
                            + " VALUES(?,?,?,?,?,?)",
                    TenantContext.get(), tool, ok, costMs,
                    error == null ? null : (error.length() > 500 ? error.substring(0, 500) : error),
                    new Timestamp(System.currentTimeMillis()));
        } catch (Exception e) {
            log.debug("工具统计写入失败: {}", e.getMessage());
        }
    }

    /** 汇总：总量、成功率、平均耗时、按工具排行 */
    public Map<String, Object> summary(int hours) {
        Map<String, Object> out = new LinkedHashMap<>();
        // 用参数传时间戳，不依赖具体数据库的时间函数
        java.sql.Timestamp since = new java.sql.Timestamp(
                System.currentTimeMillis() - Math.max(1, hours) * 3600_000L);
        String cond = "tenant_id = ? AND created_at >= ?";
        String tenantId = TenantContext.get();
        try {
            Map<String, Object> total = jdbc.queryForMap(
                    "SELECT COUNT(*) AS total,"
                            + " SUM(CASE WHEN ok THEN 1 ELSE 0 END) AS okCount,"
                            + " AVG(cost_ms) AS avgCost FROM ai_tool_stat WHERE " + cond, tenantId, since);
            out.put("total", toLong(total.get("total")));
            out.put("ok", toLong(total.get("okCount")));
            long total0 = toLong(total.get("total"));
            long ok0 = toLong(total.get("okCount"));
            out.put("successRate", total0 == 0 ? 0 : Math.round(ok0 * 1000.0 / total0) / 10.0);
            Object avg = total.get("avgCost");
            out.put("avgCostMs", avg == null ? 0 : Math.round(((Number) avg).doubleValue()));

            List<Map<String, Object>> byTool = jdbc.queryForList(
                    "SELECT tool, COUNT(*) AS calls,"
                            + " SUM(CASE WHEN ok THEN 1 ELSE 0 END) AS okCount,"
                            + " ROUND(AVG(cost_ms)) AS avgCost, MAX(cost_ms) AS maxCost"
                            + " FROM ai_tool_stat WHERE " + cond + " GROUP BY tool ORDER BY calls DESC", tenantId, since);
            List<Map<String, Object>> rows = new ArrayList<>();
            for (Map<String, Object> r : byTool) {
                long calls = toLong(r.get("calls"));
                long okc = toLong(r.get("okCount"));
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("tool", r.get("tool"));
                m.put("calls", calls);
                m.put("ok", okc);
                m.put("failed", calls - okc);
                m.put("successRate", calls == 0 ? 0 : Math.round(okc * 1000.0 / calls) / 10.0);
                m.put("avgCostMs", r.get("avgCost") == null ? 0 : toLong(r.get("avgCost")));
                m.put("maxCostMs", r.get("maxCost") == null ? 0 : toLong(r.get("maxCost")));
                rows.add(m);
            }
            out.put("byTool", rows);

            out.put("recentFailures", jdbc.queryForList(
                    "SELECT tool, error, created_at AS \"createdAt\" FROM ai_tool_stat"
                            + " WHERE ok = FALSE AND " + cond + " ORDER BY id DESC LIMIT 10", tenantId, since));
        } catch (Exception e) {
            log.warn("汇总工具统计失败: {}", e.getMessage());
            out.put("error", e.getMessage());
        }
        out.put("windowHours", hours);
        return out;
    }

    private static long toLong(Object o) {
        return o instanceof Number ? ((Number) o).longValue() : 0L;
    }
}
