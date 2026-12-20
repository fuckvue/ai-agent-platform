package com.kawa.ai.web;

import com.kawa.ai.config.AiProperties;
import com.kawa.ai.domain.DomainRuntime;
import com.kawa.ai.governance.ApprovalStore;
import com.kawa.ai.governance.ContentModerationService;
import com.kawa.ai.governance.EvalService;
import com.kawa.ai.governance.FeedbackRepository;
import com.kawa.ai.governance.ToolMetrics;
import com.kawa.ai.kb.KnowledgeBaseService;
import com.kawa.ai.rag.RagService;
import com.kawa.ai.tenant.TenantContext;
import com.kawa.ai.utils.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** 基于现有知识库、RAG、评测、反馈和治理组件的中台观测接口。 */
@Slf4j
@RestController
@RequestMapping("/ai/dashboard")
public class DashboardController {

    private final KnowledgeBaseService knowledgeBase;
    private final RagService rag;
    private final ToolMetrics toolMetrics;
    private final EvalService eval;
    private final FeedbackRepository feedback;
    private final ContentModerationService moderation;
    private final ApprovalStore approvals;
    private final AiProperties props;

    public DashboardController(KnowledgeBaseService knowledgeBase, RagService rag,
                               ToolMetrics toolMetrics, EvalService eval, FeedbackRepository feedback,
                               ContentModerationService moderation, ApprovalStore approvals, AiProperties props) {
        this.knowledgeBase = knowledgeBase;
        this.rag = rag;
        this.toolMetrics = toolMetrics;
        this.eval = eval;
        this.feedback = feedback;
        this.moderation = moderation;
        this.approvals = approvals;
        this.props = props;
    }

    @GetMapping("/summary")
    public R<Map<String, Object>> summary(@RequestParam(defaultValue = "24") int hours) {
        int window = Math.max(1, Math.min(hours, 168));
        Map<String, Object> data = dataCenter(window);
        Map<String, Object> evaluation = evaluationCenter();
        Map<String, Object> security = securityCenter();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generatedAt", System.currentTimeMillis());
        out.put("windowHours", window);
        out.put("tenant", TenantContext.get());
        out.put("domain", DomainRuntime.get());
        out.put("data", data);
        out.put("evaluation", evaluation);
        out.put("security", security);
        out.put("runtime", runtime(List.of(data, evaluation, security)));
        return R.ok(out);
    }

    private Map<String, Object> dataCenter(int hours) {
        Map<String, Object> center = new LinkedHashMap<>();
        Map<String, Object> kb = read("知识库", knowledgeBase::stats);
        Map<String, Object> ragStats = read("RAG 索引", rag::stats);
        Map<String, Object> tools = read("工具指标", () -> toolMetrics.summary(hours));
        List<String> issues = errors(kb, ragStats, tools);
        if (number(tools.get("total")) > number(tools.get("ok"))) {
            issues.add("所选时间窗口内存在工具调用失败");
        }
        if (DomainRuntime.DOC.equals(DomainRuntime.get())
                && number(kb.get("docCount")) > 0 && number(ragStats.get("chunkInMemory")) == 0) {
            issues.add("已有文档但检索索引为空");
        }
        center.put("status", issues.isEmpty() ? "UP" : "DEGRADED");
        center.put("issues", issues);
        center.put("knowledgeBase", kb);
        center.put("rag", ragStats);
        center.put("retrieval", Map.of("topK", props.getRag().getTopK(),
                "vectorWeight", props.getRag().getVectorWeight()));
        center.put("toolMetrics", tools);
        return center;
    }

    private Map<String, Object> evaluationCenter() {
        Map<String, Object> center = new LinkedHashMap<>();
        Map<String, Object> golden = read("评测集", () -> Map.of("count", eval.loadGolden().size()));
        Map<String, Object> feedbackStats = read("用户反馈", () -> feedback.stats(TenantContext.get()));
        Map<String, Object> history = read("评测历史", () -> Map.of("runs", eval.history(10)));
        List<String> issues = errors(golden, feedbackStats, history);
        if (number(golden.get("count")) == 0) issues.add("评测样本为空");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> runs = (List<Map<String, Object>>) history.getOrDefault("runs", List.of());
        center.put("status", issues.isEmpty() ? "UP" : "DEGRADED");
        center.put("issues", issues);
        center.put("goldenCases", golden.getOrDefault("count", 0));
        center.put("lastRun", runs.isEmpty() ? Map.of() : runs.get(0));
        // 趋势不包含样本正文，详细结果通过评测历史接口按需获取。
        center.put("history", runs.stream().map(run -> {
            Map<String, Object> metrics = new LinkedHashMap<>(run);
            metrics.remove("details");
            return metrics;
        }).toList());
        center.put("feedback", feedbackStats);
        return center;
    }

    private Map<String, Object> securityCenter() {
        Map<String, Object> center = new LinkedHashMap<>();
        Map<String, Object> counts = read("审批队列", approvals::stats);
        Map<String, Object> categories = read("内容审核", () -> Map.of("values", moderation.categories()));
        List<String> issues = errors(counts, categories);
        AiProperties.Governance governance = props.getGovernance();
        if (!governance.isEnabled()) issues.add("工具治理已关闭");
        if (!governance.isGuardInput()) issues.add("输入护栏已关闭");
        if (!governance.isGuardOutput()) issues.add("输出护栏已关闭");
        if (number(counts.get("UNKNOWN")) > 0) issues.add("存在执行结果待确认的审批");
        center.put("status", issues.isEmpty() ? "UP" : "DEGRADED");
        center.put("issues", issues);
        center.put("moderationCategories", categories.getOrDefault("values", List.of()));
        center.put("approvals", counts);
        center.put("pendingApprovals", counts.get("PENDING"));
        center.put("governance", Map.of(
                "enabled", governance.isEnabled(),
                "inputGuard", governance.isGuardInput(),
                "outputGuard", governance.isGuardOutput(),
                "planFirst", governance.isPlanFirst(),
                "defaultRole", governance.getDefaultRole(),
                "toolTimeoutMs", governance.getToolTimeoutMs(),
                "maxRetries", governance.getMaxRetries()));
        center.put("demo", Map.of("enabled", props.getDemo().isEnabled(),
                "dailyLimitPerIp", props.getDemo().getDailyLimitPerIp()));
        return center;
    }

    private Map<String, Object> runtime(List<Map<String, Object>> centers) {
        Map<String, Object> runtime = new LinkedHashMap<>();
        runtime.put("app", "ai-agent-platform");
        runtime.put("status", centers.stream().allMatch(c -> "UP".equals(c.get("status"))) ? "UP" : "DEGRADED");
        runtime.put("uptimeMs", ManagementFactory.getRuntimeMXBean().getUptime());
        runtime.put("llmEnabled", props.getLlm().isEnabled());
        runtime.put("llmConfigured", props.getLlm().getApiKey() != null && !props.getLlm().getApiKey().isBlank());
        runtime.put("llmModel", props.getLlm().getModel());
        runtime.put("embeddingModel", props.getEmbedding().isEnabled() ? props.getEmbedding().getModel() : "local-hash");
        return runtime;
    }

    private Map<String, Object> read(String component, Supplier<Map<String, Object>> supplier) {
        try {
            Map<String, Object> value = supplier.get();
            if (value == null || value.containsKey("error") || value.containsKey("dbError")) {
                return Map.of("error", component + "读取失败");
            }
            return value;
        } catch (Exception e) {
            log.warn("Dashboard 组件 {} 读取失败", component, e);
            return Map.of("error", component + "读取失败");
        }
    }

    @SafeVarargs
    private static List<String> errors(Map<String, Object>... values) {
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> value : values) {
            if (value.containsKey("error")) errors.add(String.valueOf(value.get("error")));
        }
        return errors;
    }

    private static long number(Object value) {
        return value instanceof Number number ? number.longValue() : 0;
    }
}
