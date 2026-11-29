package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.kawa.ai.domain.DomainRuntime;
import com.kawa.ai.llm.LlmToolSpec;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 工具注册表：Spring 把所有 {@link AgentTool} 注入进来，按「当前领域」实时过滤。
 *
 * <p>领域支持运行时切换（{@code POST /ai/domain}），所以这里不能启动时就定死，
 * 每次取工具时按 {@link DomainRuntime#get()} 现算一遍。
 */
@Slf4j
@Component
public class ToolRegistry {

    /** 全部工具，按名字索引 */
    private final Map<String, AgentTool> all = new LinkedHashMap<>();
    private final com.kawa.ai.governance.ToolMetrics metrics;

    public ToolRegistry(List<AgentTool> beans, com.kawa.ai.governance.ToolMetrics metrics) {
        this.metrics = metrics;
        beans.stream().sorted(Comparator.comparing(AgentTool::name))
                .forEach(t -> all.put(t.name(), t));
        log.info("共注册 {} 个 Agent 工具，当前领域[{}]可见 {} 个: {}",
                all.size(), DomainRuntime.get(), visible().size(), names(DomainRuntime.get()));
    }

    /** 当前领域可见的工具 */
    public Collection<AgentTool> all() {
        return visible();
    }

    public Optional<AgentTool> find(String name) {
        AgentTool t = name == null ? null : all.get(name);
        if (t == null || !match(t, DomainRuntime.get())) {
            return Optional.empty();
        }
        return Optional.of(t);
    }

    /** 审批场景用：忽略登录态找工具，便于区分「工具不存在」和「未登录」 */
    public Optional<AgentTool> findIgnoreLogin(String name) {
        AgentTool t = name == null ? null : all.get(name);
        return t == null ? Optional.empty() : Optional.of(t);
    }

    public List<LlmToolSpec> specs() {
        return specs(t -> true);
    }

    /** 只暴露通过权限校验的工具给模型 */
    public List<LlmToolSpec> specs(java.util.function.Predicate<AgentTool> filter) {
        List<LlmToolSpec> specs = new ArrayList<>();
        for (AgentTool t : visible()) {
            if (filter.test(t)) {
                specs.add(new LlmToolSpec(t.name(), t.description(), t.inputSchema()));
            }
        }
        return specs;
    }

    /** 执行工具；异常一律转成 error 结果，不让 Agent 循环崩掉 */
    public ToolOutcome invoke(String name, JsonNode args) {
        Optional<AgentTool> tool = find(name);
        if (!tool.isPresent()) {
            return ToolOutcome.error("未知工具: " + name);
        }
        long begin = System.currentTimeMillis();
        try {
            ToolOutcome outcome = tool.get().invoke(args == null ? Json.MAPPER.createObjectNode() : args);
            long cost = System.currentTimeMillis() - begin;
            log.debug("工具 {} 执行完成, 耗时 {} ms", name, cost);
            if (outcome == null) {
                metrics.record(name, false, cost, "工具无返回");
                return ToolOutcome.error("工具无返回: " + name);
            }
            metrics.record(name, !outcome.isError(), cost, outcome.isError() ? outcome.getText() : null);
            return outcome;
        } catch (Exception e) {
            log.warn("工具 {} 执行失败: {}", name, e.getMessage());
            metrics.record(name, false, System.currentTimeMillis() - begin, e.getMessage());
            return ToolOutcome.error("工具执行失败: " + e.getMessage());
        }
    }

    public String describeAll() {
        StringBuilder sb = new StringBuilder();
        for (AgentTool t : visible()) {
            sb.append("- ").append(t.name()).append(": ").append(t.description()).append('\n');
        }
        return sb.toString();
    }

    /** 切换领域后打一行日志，方便排查 */
    public void logSwitch(String domain) {
        log.info("领域切换 -> [{}]，可见 {} 个工具: {}", domain, visible().size(), names(domain));
    }

    private Collection<AgentTool> visible() {
        String domain = DomainRuntime.get();
        List<AgentTool> out = new ArrayList<>();
        for (AgentTool t : all.values()) {
            if (match(t, domain)) {
                out.add(t);
            }
        }
        return Collections.unmodifiableList(out);
    }

    private static boolean match(AgentTool t, String domain) {
        if (!("*".equals(t.domain()) || t.domain().equalsIgnoreCase(domain))) {
            return false;
        }
        // 旅游业务的工具要求登录（账号来自 trip_user）
        return !t.requiresLogin() || com.kawa.ai.auth.AuthContext.isLoggedIn();
    }

    private List<String> names(String domain) {
        List<String> out = new ArrayList<>();
        for (AgentTool t : all.values()) {
            if (match(t, domain)) {
                out.add(t.name());
            }
        }
        return out;
    }
}
