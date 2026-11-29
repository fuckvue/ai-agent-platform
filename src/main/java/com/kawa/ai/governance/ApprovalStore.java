package com.kawa.ai.governance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.tenant.TenantContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 待审批队列 + 审批通过后的结果缓存。
 *
 * <p>流程：模型要调写操作 → 创建 pending → 前端展示「待审批」→ 人批准后
 * 预执行一次并把结果缓存起来 → 模型再次调用同一工具时直接返回缓存（幂等放行）。
 *
 * <p>持久化：优先 Redis（重启不丢、多实例可共享），连不上退回内存。
 * <pre>
 *   ai:appr:{tenant}:{id}           STRING  JSON 审批单，TTL 3 天
 *   ai:appr:index:{tenant}          ZSET    id → createdAt，用于列表
 *   ai:appr:ok:{tenant}:{hash}      STRING  审批通过后的执行结果
 * </pre>
 */
@Slf4j
@Component
public class ApprovalStore {

    /** 一条待审批记录 */
    public static class Pending {
        private final String id;
        private final String sessionId;
        private final String tool;
        private final String args;
        private final String role;
        private final long createdAt;
        /** 申请人：审批后要用他的身份执行，不能用审批人 */
        private final Long actorId;
        private final String actorNickname;
        private final String actorTripToken;

        Pending(String sessionId, String tool, String args, String role,
                Long actorId, String actorNickname, String actorTripToken) {
            this(UUID.randomUUID().toString().substring(0, 8), sessionId, tool, args, role,
                    System.currentTimeMillis(), actorId, actorNickname, actorTripToken);
        }

        Pending(String id, String sessionId, String tool, String args, String role, long createdAt,
                Long actorId, String actorNickname, String actorTripToken) {
            this.id = id;
            this.sessionId = sessionId;
            this.tool = tool;
            this.args = args;
            this.role = role;
            this.createdAt = createdAt;
            this.actorId = actorId;
            this.actorNickname = actorNickname;
            this.actorTripToken = actorTripToken;
        }

        public String getId() { return id; }
        public String getSessionId() { return sessionId; }
        public String getTool() { return tool; }
        public String getArgs() { return args; }
        public String getRole() { return role; }
        public long getCreatedAt() { return createdAt; }
        public Long getActorId() { return actorId; }
        public String getActorNickname() { return actorNickname; }
        public String getActorTripToken() { return actorTripToken; }
    }

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final int ttlDays;

    /** Redis 不可用时的兜底 */
    private final Map<String, Pending> memPending = new ConcurrentHashMap<>();
    private final Map<String, String> memApproved = new ConcurrentHashMap<>();

    public ApprovalStore(ObjectProvider<StringRedisTemplate> redisProvider, ObjectMapper mapper,
                         AiProperties props) {
        this.redis = redisProvider.getIfAvailable();
        this.mapper = mapper;
        this.ttlDays = Math.max(1, props.getAgent().getSessionTtlDays());
        log.info("审批单存储：{}", redis != null && ping() ? "Redis（重启不丢）" : "内存（重启清空）");
    }

    private boolean ping() {
        try {
            return redis != null && redis.getConnectionFactory().getConnection().ping() != null;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------ 待审批

    public Pending create(String sessionId, String tool, String args, String role,
                          Long actorId, String actorNickname, String actorTripToken) {
        // 同一个调用不重复建单
        for (Pending p : list()) {
            if (p.sessionId.equals(sessionId) && p.tool.equals(tool) && p.args.equals(args)) {
                return p;
            }
        }
        Pending p = new Pending(sessionId, tool, args, role, actorId, actorNickname, actorTripToken);
        save(p);
        return p;
    }

    public Collection<Pending> list() {
        List<Pending> out = new ArrayList<>();
        String tenant = TenantContext.get();
        if (redis == null) {
            return new ArrayList<>(memPending.values());
        }
        try {
            java.util.Set<String> ids = redis.opsForZSet().range(redisIndex(tenant), 0, -1);
            if (ids == null) {
                return out;
            }
            for (String id : ids) {
                Pending p = load(tenant, id);
                if (p != null) {
                    out.add(p);
                }
            }
        } catch (Exception e) {
            log.warn("读取审批单失败，退回内存: {}", e.getMessage());
            return new ArrayList<>(memPending.values());
        }
        return out;
    }

    public Pending get(String id) {
        String tenant = TenantContext.get();
        if (redis == null) {
            return memPending.get(id);
        }
        try {
            return load(tenant, id);
        } catch (Exception e) {
            return memPending.get(id);
        }
    }

    public Pending remove(String id) {
        String tenant = TenantContext.get();
        Pending p = get(id);
        if (redis == null) {
            memPending.remove(id);
            return p;
        }
        try {
            redis.delete(redisKey(tenant, id));
            redis.opsForZSet().remove(redisIndex(tenant), id);
        } catch (Exception e) {
            log.warn("删除审批单失败: {}", e.getMessage());
        }
        memPending.remove(id);
        return p;
    }

    // ------------------------------------------------------------ 审批结果

    /** 审批通过：记录结果，供下次同样调用直接放行 */
    public void approve(Pending p, String resultText) {
        String value = resultText == null ? "" : resultText;
        memApproved.put(memKey(p.getSessionId(), p.getTool(), p.getArgs()), value);
        if (redis == null) {
            return;
        }
        try {
            redis.opsForValue().set(redisOkKey(TenantContext.get(), p.getSessionId(), p.getTool(), p.getArgs()),
                    value, ttlDays, TimeUnit.DAYS);
        } catch (Exception e) {
            log.warn("写入审批结果失败: {}", e.getMessage());
        }
    }

    public String approvedResult(String sessionId, String tool, String args) {
        String mem = memApproved.get(memKey(sessionId, tool, args));
        if (mem != null || redis == null) {
            return mem;
        }
        try {
            return redis.opsForValue().get(redisOkKey(TenantContext.get(), sessionId, tool, args));
        } catch (Exception e) {
            return null;
        }
    }

    public boolean isApproved(String sessionId, String tool, String args) {
        return approvedResult(sessionId, tool, args) != null;
    }

    public void clearSession(String sessionId) {
        for (Pending p : list()) {
            if (p.getSessionId().equals(sessionId)) {
                remove(p.getId());
            }
        }
        memApproved.keySet().removeIf(k -> k.startsWith(sessionId + "|"));
    }

    public List<String> snapshot() {
        List<String> out = new ArrayList<>();
        for (Pending p : list()) {
            out.add(p.getId() + " " + p.getTool() + " " + p.getArgs());
        }
        return out;
    }

    // ------------------------------------------------------------ 内部

    private void save(Pending p) {
        memPending.put(p.getId(), p);
        if (redis == null) {
            return;
        }
        String tenant = TenantContext.get();
        try {
            ObjectNode n = mapper.createObjectNode();
            n.put("id", p.getId());
            n.put("sessionId", p.getSessionId());
            n.put("tool", p.getTool());
            n.put("args", p.getArgs());
            n.put("role", p.getRole());
            n.put("createdAt", p.getCreatedAt());
            if (p.getActorId() != null) n.put("actorId", p.getActorId());
            if (p.getActorNickname() != null) n.put("actorNickname", p.getActorNickname());
            if (p.getActorTripToken() != null) n.put("actorTripToken", p.getActorTripToken());
            redis.opsForValue().set(redisKey(tenant, p.getId()), mapper.writeValueAsString(n),
                    ttlDays, TimeUnit.DAYS);
            redis.opsForZSet().add(redisIndex(tenant), p.getId(), p.getCreatedAt());
        } catch (Exception e) {
            log.warn("持久化审批单失败（仅内存可用）: {}", e.getMessage());
        }
    }

    private Pending load(String tenant, String id) {
        String json;
        try {
            json = redis.opsForValue().get(redisKey(tenant, id));
        } catch (Exception e) {
            return memPending.get(id);
        }
        if (json == null) {
            return memPending.get(id);
        }
        try {
            JsonNode n = mapper.readTree(json);
            return new Pending(n.path("id").asText(id), n.path("sessionId").asText(""),
                    n.path("tool").asText(""), n.path("args").asText(""),
                    n.path("role").asText(""), n.path("createdAt").asLong(),
                    n.hasNonNull("actorId") ? n.get("actorId").asLong() : null,
                    n.path("actorNickname").asText(null),
                    n.path("actorTripToken").asText(null));
        } catch (Exception e) {
            return memPending.get(id);
        }
    }

    private static String redisKey(String tenant, String id) {
        return "ai:appr:" + tenant + ":" + id;
    }

    private static String redisIndex(String tenant) {
        return "ai:appr:index:" + tenant;
    }

    private static String redisOkKey(String tenant, String sessionId, String tool, String args) {
        return "ai:appr:ok:" + tenant + ":" + Integer.toHexString(memKey(sessionId, tool, args).hashCode());
    }

    private static String memKey(String sessionId, String tool, String args) {
        return sessionId + "|" + tool + "|" + (args == null ? "" : args);
    }
}
