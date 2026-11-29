package com.kawa.ai.governance;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

/**
 * 用户反馈（点赞/点踩）落库，用于数据回流：bad case 导出成评测用例。
 */
@Slf4j
@Repository
public class FeedbackRepository {

    private final JdbcTemplate jdbc;

    public FeedbackRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long save(String tenant, String sessionId, String question, String answer, int rating, String comment, String role) {
        jdbc.update("INSERT INTO ai_feedback(tenant_id, session_id, question, answer, rating, comment, role, created_at)"
                        + " VALUES(?,?,?,?,?,?,?,?)",
                tenant, sessionId, question, answer, rating, comment, role, new Timestamp(System.currentTimeMillis()));
        Long id = jdbc.queryForObject("SELECT MAX(id) FROM ai_feedback", Long.class);
        return id == null ? 0 : id;
    }

    public List<Map<String, Object>> listBad(String tenant, int limit) {
        return jdbc.queryForList("SELECT id, tenant_id AS \"tenantId\", session_id AS \"sessionId\", question, answer,"
                + " comment, created_at AS \"createdAt\" FROM ai_feedback"
                + " WHERE rating < 0 AND tenant_id = ? ORDER BY id DESC LIMIT ?", tenant, Math.max(1, limit));
    }

    public Map<String, Object> stats(String tenant) {
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM ai_feedback WHERE tenant_id = ?", Long.class, tenant);
        Long good = jdbc.queryForObject("SELECT COUNT(*) FROM ai_feedback WHERE rating > 0 AND tenant_id = ?", Long.class, tenant);
        Long bad = jdbc.queryForObject("SELECT COUNT(*) FROM ai_feedback WHERE rating < 0 AND tenant_id = ?", Long.class, tenant);
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("total", total);
        m.put("good", good);
        m.put("bad", bad);
        return m;
    }
}
