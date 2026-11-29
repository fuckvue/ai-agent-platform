package com.kawa.ai.agent;

import com.kawa.ai.llm.LlmMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 基于 JDBC（H2 / MySQL）的会话存储，作为 Redis 不可用时的兜底。按租户隔离。
 */
public class JdbcSessionStore implements SessionStore {

    private final SessionRepository repository;

    public JdbcSessionStore(SessionRepository repository) {
        this.repository = repository;
    }

    @Override
    public String name() {
        return "db";
    }

    @Override
    public List<LlmMessage> get(String tenant, String sessionId, int limit) {
        List<Map<String, Object>> rows = repository.loadRecent(tenant, sessionId, limit);
        List<LlmMessage> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            String role = String.valueOf(r.get("role"));
            String content = r.get("content") == null ? "" : String.valueOf(r.get("content"));
            out.add("user".equals(role) ? LlmMessage.user(content) : LlmMessage.assistant(content));
        }
        return out;
    }

    @Override
    public void append(String tenant, String sessionId, String role, String content) {
        repository.append(tenant, sessionId, role, content);
    }

    @Override
    public void clear(String tenant, String sessionId) {
        repository.clear(tenant, sessionId);
    }

    @Override
    public int count(String tenant) {
        return repository.sessionCount(tenant);
    }

    @Override
    public List<Map<String, Object>> list(String tenant, int limit) {
        return repository.listSessions(tenant, limit);
    }

    @Override
    public int purge(int days) {
        return repository.purgeOlderThan(days);
    }
}
