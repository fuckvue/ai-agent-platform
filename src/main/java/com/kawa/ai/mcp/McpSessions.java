package com.kawa.ai.mcp;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MCP 会话管理：initialize 时发一个 Mcp-Session-Id，后续请求带上即可。
 * 只做轻量的存活表，不存状态。
 */
@Component
public class McpSessions {

    private static final long TTL_MILLIS = 2 * 60 * 60 * 1000L;

    private final Map<String, Long> sessions = new ConcurrentHashMap<>();

    public String create() {
        String id = UUID.randomUUID().toString();
        sessions.put(id, System.currentTimeMillis());
        cleanup();
        return id;
    }

    public boolean isValid(String id) {
        if (id == null) {
            return false;
        }
        Long created = sessions.get(id);
        return created != null && System.currentTimeMillis() - created < TTL_MILLIS;
    }

    public void remove(String id) {
        if (id != null) {
            sessions.remove(id);
        }
    }

    public int size() {
        return sessions.size();
    }

    private void cleanup() {
        long now = Instant.now().toEpochMilli();
        sessions.entrySet().removeIf(e -> now - e.getValue() > TTL_MILLIS);
    }
}
