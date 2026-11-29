package com.kawa.ai.governance;

import com.fasterxml.jackson.databind.JsonNode;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.ToolOutcome;
import com.kawa.ai.tool.ToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 工具治理：权限校验 → 审批拦截 → 超时/重试 → 幂等缓存。
 *
 * <p>Agent 循环只和它打交道，不直接调 ToolRegistry。
 */
@Slf4j
@Component
public class ToolGovernor {

    public enum Status { OK, DENIED, PENDING, ERROR }

    /** 治理结果 */
    public static class Result {
        private final Status status;
        private final ToolOutcome outcome;
        private final String approvalId;
        private final String message;

        Result(Status status, ToolOutcome outcome, String approvalId, String message) {
            this.status = status;
            this.outcome = outcome;
            this.approvalId = approvalId;
            this.message = message;
        }

        public static Result ok(ToolOutcome outcome) { return new Result(Status.OK, outcome, null, null); }
        public static Result denied(String msg) { return new Result(Status.DENIED, ToolOutcome.error(msg), null, msg); }
        public static Result pending(String id, String msg) { return new Result(Status.PENDING, ToolOutcome.error(msg), id, msg); }

        public Status getStatus() { return status; }
        public ToolOutcome getOutcome() { return outcome; }
        public String getApprovalId() { return approvalId; }
        public String getMessage() { return message; }
        public boolean isPending() { return status == Status.PENDING; }
        public boolean isDenied() { return status == Status.DENIED; }
    }

    private static class CacheEntry {
        final ToolOutcome outcome;
        final long expireAt;

        CacheEntry(ToolOutcome outcome, long expireAt) {
            this.outcome = outcome;
            this.expireAt = expireAt;
        }
    }

    private final ToolRegistry registry;
    private final ToolPolicy policy;
    private final ApprovalStore approvals;
    private final AiProperties props;
    private final com.kawa.ai.tenant.TenantPolicy tenantPolicy;
    private final ToolMetrics metrics;
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "tool-exec");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public ToolGovernor(ToolRegistry registry, ToolPolicy policy, ApprovalStore approvals, AiProperties props,
                        com.kawa.ai.tenant.TenantPolicy tenantPolicy, ToolMetrics metrics) {
        this.registry = registry;
        this.policy = policy;
        this.approvals = approvals;
        this.props = props;
        this.tenantPolicy = tenantPolicy;
        this.metrics = metrics;
    }

    public Result invoke(String name, JsonNode args, String role, String sessionId) {
        Optional<AgentTool> found = registry.find(name);
        if (!found.isPresent()) {
            return Result.denied("未知工具: " + name);
        }
        AgentTool tool = found.get();

        // 0) 租户级限制：某些租户不允许任何写操作
        String tenant = com.kawa.ai.tenant.TenantContext.get();
        if (tool.writeOperation() && !tenantPolicy.writeAllowed(tenant)) {
            log.warn("租户 {} 不允许写操作: {}", tenant, name);
            return Result.denied("当前租户（" + tenant + "）未开通写操作权限");
        }

        // 1) 权限
        if (!policy.allowed(tool, role)) {
            log.warn("权限拒绝: role={} tool={}", role, name);
            return Result.denied("当前角色（" + role + "）无权调用工具 " + name);
        }

        String argsText = args == null ? "{}" : args.toString();
        com.kawa.ai.auth.AuthUser actor = com.kawa.ai.auth.AuthContext.get();
        String cacheKey = java.util.Arrays.asList(tenant, actor == null ? null : actor.getUserId(), sessionId, name, argsText).stream()
                .map(String::valueOf).map(value -> value.length() + ":" + value).collect(java.util.stream.Collectors.joining());

        // Every Agent write requires an explicit, durable approval, including admin requests.
        if (tool.writeOperation()) {
            if (actor == null || actor.getUserId() == null || actor.getToken() == null || props.getDemo().isEnabled()
                    || policy.level(role) < policy.level(tool.requiredRole())) {
                return Result.denied("写操作需要以有权限的用户身份登录");
            }
            ApprovalStore.Pending p = approvals.create(sessionId, name, argsText, role, actor.getUserId(),
                    com.kawa.ai.auth.AuthStore.digest(actor.getToken()));
            switch (p.getState()) {
                case SUCCEEDED: return Result.ok(ToolOutcome.of(textNode(name, p.getResult())));
                case REJECTED: return Result.denied("此审批请求已被拒绝：" + p.getId());
                case UNKNOWN:
                case EXECUTING: return Result.denied("此请求执行结果尚未确认，不会重发：" + p.getId());
                default: return Result.pending(p.getId(), "写操作需要人工审批：" + name + "（审批单 " + p.getId() + "）");
            }
        }

        // 3) 幂等缓存（只读工具）
        if (!tool.writeOperation()) {
            CacheEntry e = cache.get(cacheKey);
            if (e != null && e.expireAt > System.currentTimeMillis()) {
                return Result.ok(e.outcome);
            }
        }

        // 4) 执行（超时 + 只读重试）
        long begin = System.currentTimeMillis();
        ToolOutcome outcome = executeWithTimeout(tool, args, name);
        if (outcome.isError() && !tool.writeOperation()) {
            int retries = Math.max(0, props.getGovernance().getMaxRetries());
            for (int i = 0; i < retries && outcome.isError(); i++) {
                try {
                    Thread.sleep(Math.max(0, props.getGovernance().getRetryBackoffMs()));
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
                log.info("工具重试 {}/{}: {}", i + 1, retries, name);
                outcome = executeWithTimeout(tool, args, name);
            }
        }

        metrics.record(name, !outcome.isError(), System.currentTimeMillis() - begin,
                outcome.isError() ? outcome.getText() : null);

        if (!tool.writeOperation() && !outcome.isError()) {
            long ttl = Math.max(1, props.getGovernance().getIdempotentTtlSeconds()) * 1000;
            cache.put(cacheKey, new CacheEntry(outcome, System.currentTimeMillis() + ttl));
        }
        return Result.ok(outcome);
    }

    /** 审批场景：忽略登录态找工具（用来区分工具不存在 / 未登录） */
    public java.util.Optional<com.kawa.ai.tool.AgentTool> findToolForApproval(String name) {
        return registry.findIgnoreLogin(name);
    }

    /** 审批通过后由 Controller 调用：直接执行，不走审批 */
    public ToolOutcome executeDirect(String name, JsonNode args) {
        if (ApprovalExecution.key() == null) return ToolOutcome.error("缺少已领取的审批单");
        return registry.invoke(name, args);
    }

    private ToolOutcome executeWithTimeout(AgentTool tool, JsonNode args, String name) {
        int timeout = Math.max(1000, props.getGovernance().getToolTimeoutMs());
        // ThreadLocal 的登录态不会自动带到线程池，这里手动传进去
        final com.kawa.ai.auth.AuthUser actor = com.kawa.ai.auth.AuthContext.get();
        final String tenant = com.kawa.ai.tenant.TenantContext.get();
        Future<ToolOutcome> future = pool.submit(() -> {
            com.kawa.ai.tenant.TenantContext.set(tenant);
            if (actor != null) {
                com.kawa.ai.auth.AuthContext.set(actor);
            }
            try {
                return tool.invoke(args);
            } finally {
                com.kawa.ai.auth.AuthContext.clear();
                com.kawa.ai.tenant.TenantContext.clear();
            }
        });
        try {
            return future.get(timeout, TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            future.cancel(true);
            log.warn("工具超时 {}ms: {}", timeout, name);
            return ToolOutcome.error("工具执行超时（>" + timeout + "ms）: " + name);
        } catch (Exception e) {
            log.warn("工具执行异常 {}: {}", name, e.getMessage());
            return ToolOutcome.error("工具执行失败: " + e.getMessage());
        }
    }

    private static com.fasterxml.jackson.databind.node.ObjectNode textNode(String name, String text) {
        com.fasterxml.jackson.databind.node.ObjectNode n = com.kawa.ai.tool.Json.MAPPER.createObjectNode();
        n.put("tool", name);
        n.put("text", text == null ? "" : text);
        return n;
    }
}
