package com.kawa.ai.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.governance.ApprovalStore;
import com.kawa.ai.governance.EvalService;
import com.kawa.ai.governance.FeedbackRepository;
import com.kawa.ai.governance.ToolGovernor;
import com.kawa.ai.tool.ToolOutcome;
import com.kawa.ai.utils.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 治理层接口：审批、反馈回流、评测。
 */
@Slf4j
@RestController
@RequestMapping("/ai")
public class GovernanceController {

    private final ApprovalStore approvals;
    private final ToolGovernor governor;
    private final FeedbackRepository feedback;
    private final EvalService eval;
    private final ObjectMapper mapper;
    private final AiProperties props;
    private final com.kawa.ai.governance.ToolMetrics toolMetrics;
    private final com.kawa.ai.governance.ContentModerationService moderation;

    public GovernanceController(ApprovalStore approvals, ToolGovernor governor,
                                FeedbackRepository feedback, EvalService eval,
                                ObjectMapper mapper, AiProperties props,
                                com.kawa.ai.governance.ToolMetrics toolMetrics,
                                com.kawa.ai.governance.ContentModerationService moderation) {
        this.approvals = approvals;
        this.governor = governor;
        this.feedback = feedback;
        this.eval = eval;
        this.mapper = mapper;
        this.props = props;
        this.toolMetrics = toolMetrics;
        this.moderation = moderation;
    }

    // ------------------------------------------------------------------ HITL

    @GetMapping("/approvals")
    public R<List<Map<String, Object>>> approvals() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ApprovalStore.Pending p : approvals.list()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("sessionId", p.getSessionId());
            m.put("tool", p.getTool());
            m.put("args", p.getArgs());
            m.put("role", p.getRole());
            m.put("createdAt", p.getCreatedAt());
            out.add(m);
        }
        return R.ok(out);
    }

    @PostMapping("/approvals/{id}/approve")
    public R<Map<String, Object>> approve(@PathVariable String id) {
        ApprovalStore.Pending p = approvals.get(id);
        if (p == null) {
            return R.error(R.CODE_ERROR_PARAM, "审批单不存在或已处理: " + id);
        }
        // 审批是有身份的操作：旅游业务必须登录后才能批
        com.kawa.ai.tool.AgentTool tool = governor.findToolForApproval(p.getTool()).orElse(null);
        if (tool == null) {
            return R.error(R.CODE_ERROR_PARAM, "审批单引用的工具不存在: " + p.getTool());
        }
        if (tool.requiresLogin() && !com.kawa.ai.auth.AuthContext.isLoggedIn()) {
            return R.error(401, "请先登录后再审批");
        }

        JsonNode args;
        try {
            args = mapper.readTree(p.getArgs() == null ? "{}" : p.getArgs());
        } catch (Exception e) {
            args = mapper.createObjectNode();
        }
        // 用「申请人」的身份执行，而不是审批人：否则创建者/删除者会记成审批人
        com.kawa.ai.auth.AuthUser approver = com.kawa.ai.auth.AuthContext.get();
        com.kawa.ai.auth.AuthUser actor = null;
        if (p.getActorId() != null) {
            actor = com.kawa.ai.auth.AuthUser.builder()
                    .userId(p.getActorId()).nickname(p.getActorNickname())
                    .tripToken(p.getActorTripToken()).build();
        }
        if (actor != null) {
            com.kawa.ai.auth.AuthContext.set(actor);
        }
        ToolOutcome outcome;
        try {
            outcome = governor.executeDirect(p.getTool(), args);
        } finally {
            if (actor != null) {
                if (approver != null) {
                    com.kawa.ai.auth.AuthContext.set(approver);
                } else {
                    com.kawa.ai.auth.AuthContext.clear();
                }
            }
        }
        approvals.approve(p, outcome.getText());
        approvals.remove(id);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("approved", true);
        m.put("tool", p.getTool());
        m.put("result", outcome.getText());
        log.info("审批通过: {} {} -> {}", p.getSessionId(), p.getTool(), outcome.isError() ? "失败" : "成功");
        return R.ok(m);
    }

    @PostMapping("/approvals/{id}/reject")
    public R<Map<String, Object>> reject(@PathVariable String id) {
        ApprovalStore.Pending p = approvals.remove(id);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("approved", false);
        m.put("tool", p == null ? null : p.getTool());
        return R.ok(m);
    }

    // ------------------------------------------------------------------ 数据回流

    @PostMapping("/feedback")
    public R<Map<String, Object>> feedback(@RequestBody Map<String, Object> body) {
        String sessionId = str(body.get("sessionId"));
        String question = str(body.get("question"));
        String answer = str(body.get("answer"));
        int rating = body.get("rating") instanceof Number ? ((Number) body.get("rating")).intValue() : 0;
        String comment = str(body.get("comment"));
        String role = str(body.get("role"));
        long id = feedback.save(com.kawa.ai.tenant.TenantContext.get(), sessionId, question, answer, rating, comment, role);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("rating", rating);
        return R.ok(m);
    }

    @GetMapping("/feedback/bad")
    public R<List<Map<String, Object>>> badCases(@RequestParam(defaultValue = "20") int limit) {
        return R.ok(feedback.listBad(com.kawa.ai.tenant.TenantContext.get(), limit));
    }

    @GetMapping("/feedback/stats")
    public R<Map<String, Object>> feedbackStats() {
        return R.ok(feedback.stats(com.kawa.ai.tenant.TenantContext.get()));
    }

    // ------------------------------------------------------------------ 评测

    @GetMapping("/eval/cases")
    public R<List<Map<String, Object>>> evalCases() {
        return R.ok(eval.loadGolden());
    }

    @PostMapping("/eval/run")
    public R<Map<String, Object>> runEval(@RequestParam(defaultValue = "0") int limit) {
        return R.ok(eval.run(limit));
    }

    /** 内容审核测试：直接看一段文本能不能放行 */
    @PostMapping("/moderation/check")
    public R<Map<String, Object>> moderate(@RequestParam String text) {
        com.kawa.ai.governance.ContentModerationService.Verdict v = moderation.moderate(text);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("allowed", v.allowed);
        m.put("category", v.category);
        m.put("reason", v.reason);
        m.put("source", v.source);
        return R.ok(m);
    }

    /** 工具调用统计：成功率、耗时、失败排行 */
    @GetMapping("/tool-stats")
    public R<Map<String, Object>> toolStats(@RequestParam(defaultValue = "24") int hours) {
        return R.ok(toolMetrics.summary(hours));
    }

    /** 治理配置回显，方便排查 */
    @GetMapping("/governance/config")
    public R<AiProperties.Governance> governanceConfig() {
        return R.ok(props.getGovernance());
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
