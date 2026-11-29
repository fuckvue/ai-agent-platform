package com.kawa.ai.agent;

import com.kawa.ai.llm.LlmMessage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

/**
 * 会话消息持久化（按租户隔离）：会话状态落库，重启不丢。
 */
@Repository
public class SessionRepository {

    private final JdbcTemplate jdbc;

    public SessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void append(String tenant, String sessionId, String role, String content) {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        jdbc.update("INSERT INTO ai_session_message(tenant_id, session_id, role, content, created_at) VALUES(?,?,?,?,?)",
                tenant, sessionId, role, content, now);
        Integer exists = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_session WHERE tenant_id = ? AND session_id = ?",
                Integer.class, tenant, sessionId);
        if (exists == null || exists == 0) {
            jdbc.update("INSERT INTO ai_session(tenant_id, session_id, updated_at) VALUES(?,?,?)", tenant, sessionId, now);
        } else {
            jdbc.update("UPDATE ai_session SET updated_at = ? WHERE tenant_id = ? AND session_id = ?",
                    now, tenant, sessionId);
        }
    }

    public List<Map<String, Object>> loadRecent(String tenant, String sessionId, int limit) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT role, content FROM ai_session_message WHERE tenant_id = ? AND session_id = ?"
                        + " ORDER BY id DESC LIMIT ?", tenant, sessionId, Math.max(1, limit));
        java.util.Collections.reverse(rows);
        return rows;
    }

    public void clear(String tenant, String sessionId) {
        jdbc.update("DELETE FROM ai_session_message WHERE tenant_id = ? AND session_id = ?", tenant, sessionId);
        jdbc.update("DELETE FROM ai_session WHERE tenant_id = ? AND session_id = ?", tenant, sessionId);
    }

    public int sessionCount(String tenant) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM ai_session WHERE tenant_id = ?", Long.class, tenant);
        return n == null ? 0 : n.intValue();
    }

    public List<Map<String, Object>> listSessions(String tenant, int limit) {
        return jdbc.queryForList("SELECT s.tenant_id AS \"tenantId\", s.session_id AS \"sessionId\","
                + " s.updated_at AS \"updatedAt\","
                + " (SELECT COUNT(*) FROM ai_session_message m" 
                + "  WHERE m.tenant_id = s.tenant_id AND m.session_id = s.session_id) AS \"messages\""
                + " FROM ai_session s WHERE s.tenant_id = ? ORDER BY s.updated_at DESC LIMIT ?",
                tenant, Math.max(1, limit));
    }

    /** 清理 N 天前所有租户的会话，防止表无限增长 */
    public int purgeOlderThan(int days) {
        if (days <= 0) {
            return 0;
        }
        Timestamp before = new Timestamp(System.currentTimeMillis() - days * 24L * 3600 * 1000);
        int n = jdbc.update("DELETE FROM ai_session_message WHERE created_at < ?", before);
        jdbc.update("DELETE FROM ai_session WHERE updated_at < ?", before);
        return n;
    }
}
