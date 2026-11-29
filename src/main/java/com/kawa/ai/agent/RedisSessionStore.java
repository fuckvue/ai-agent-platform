package com.kawa.ai.agent;

import com.kawa.ai.llm.LlmMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 基于本机 Redis 的会话存储（按租户隔离）。
 *
 * <p>结构：
 * <pre>
 *   ai:sess:{tenant}:{sessionId}   LIST  「role\u0001content」，最新在头部
 *   ai:sess:index:{tenant}         ZSET  member=sessionId，score=最后活跃时间
 * </pre>
 * 消息 key 带 TTL，过期自动清理。
 */
@Slf4j
public class RedisSessionStore implements SessionStore {

    private static final String KEY_PREFIX = "ai:sess:";
    private static final String INDEX_PREFIX = "ai:sess:index:";

    private final StringRedisTemplate redis;
    private final int ttlDays;

    public RedisSessionStore(StringRedisTemplate redis, int ttlDays) {
        this.redis = redis;
        this.ttlDays = Math.max(1, ttlDays);
    }

    @Override
    public String name() {
        return "redis";
    }

    public boolean ping() {
        try {
            return redis.getConnectionFactory().getConnection().ping() != null;
        } catch (Exception e) {
            log.warn("Redis 不可用: {}", e.getMessage());
            return false;
        }
    }

    private static String key(String tenant, String sid) {
        return KEY_PREFIX + tenant + ":" + sid;
    }

    private static String index(String tenant) {
        return INDEX_PREFIX + tenant;
    }

    @Override
    public List<LlmMessage> get(String tenant, String sessionId, int limit) {
        List<LlmMessage> out = new ArrayList<>();
        try {
            List<String> rows = redis.opsForList().range(key(tenant, sessionId), 0, Math.max(0, limit - 1));
            if (rows == null) {
                return out;
            }
            for (int i = rows.size() - 1; i >= 0; i--) {
                String[] parts = rows.get(i).split("\u0001", 2);
                if (parts.length < 2) {
                    continue;
                }
                out.add("user".equals(parts[0]) ? LlmMessage.user(parts[1]) : LlmMessage.assistant(parts[1]));
            }
        } catch (Exception e) {
            log.warn("读取 Redis 会话失败: {}", e.getMessage());
        }
        return out;
    }

    @Override
    public void append(String tenant, String sessionId, String role, String content) {
        try {
            String k = key(tenant, sessionId);
            redis.opsForList().leftPush(k, role + "\u0001" + (content == null ? "" : content));
            Long ttl = redis.getExpire(k);
            if (ttl == null || ttl < 0) {
                redis.expire(k, ttlDays, TimeUnit.DAYS);
            }
            redis.opsForZSet().add(index(tenant), sessionId, System.currentTimeMillis());
        } catch (Exception e) {
            log.warn("写入 Redis 会话失败: {}", e.getMessage());
        }
    }

    @Override
    public void trim(String tenant, String sessionId, int max) {
        try {
            redis.opsForList().trim(key(tenant, sessionId), 0, Math.max(0, max - 1));
        } catch (Exception ignored) {
            // 裁剪失败不影响主流程
        }
    }

    @Override
    public void clear(String tenant, String sessionId) {
        try {
            redis.delete(key(tenant, sessionId));
            redis.opsForZSet().remove(index(tenant), sessionId);
        } catch (Exception e) {
            log.warn("清空 Redis 会话失败: {}", e.getMessage());
        }
    }

    @Override
    public int count(String tenant) {
        try {
            Long n = redis.opsForZSet().zCard(index(tenant));
            return n == null ? 0 : n.intValue();
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public List<Map<String, Object>> list(String tenant, int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            java.util.Set<org.springframework.data.redis.core.ZSetOperations.TypedTuple<String>> set =
                    redis.opsForZSet().reverseRangeWithScores(index(tenant), 0, Math.max(0, limit - 1));
            if (set == null) {
                return out;
            }
            for (org.springframework.data.redis.core.ZSetOperations.TypedTuple<String> t : set) {
                String sid = t.getValue();
                if (sid == null) {
                    continue;
                }
                Long size = redis.opsForList().size(key(tenant, sid));
                Double score = t.getScore();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("tenantId", tenant);
                m.put("sessionId", sid);
                m.put("messages", size == null ? 0 : size);
                m.put("updatedAt", score == null ? null : new Date(score.longValue()));
                m.put("store", "redis");
                out.add(m);
            }
        } catch (Exception e) {
            log.warn("列出 Redis 会话失败: {}", e.getMessage());
        }
        return out;
    }

    @Override
    public int purge(int days) {
        return 0;
    }
}
