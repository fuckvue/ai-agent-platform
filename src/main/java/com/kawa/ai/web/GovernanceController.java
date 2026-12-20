package com.kawa.ai.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.auth.AuthContext;
import com.kawa.ai.auth.AuthStore;
import com.kawa.ai.auth.AuthUser;
import com.kawa.ai.governance.ApprovalExecution;
import com.kawa.ai.governance.ToolPolicy;
import com.kawa.ai.tenant.TenantContext;
import com.kawa.ai.tenant.TenantRepository;
import com.kawa.ai.tool.AgentTool;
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

    private final com.kawa.ai.tenant.TenantPolicy tenantPolicy;
    private final ApprovalStore approvals;
    private final AuthStore authStore;
    private final TenantRepository tenants;
    private final ToolPolicy toolPolicy;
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
                                com.kawa.ai.governance.ContentModerationService moderation, com.kawa.ai.tenant.TenantPolicy tenantPolicy,
                                AuthStore authStore, TenantRepository tenants, ToolPolicy toolPolicy) {
        this.authStore = authStore;
        this.tenants = tenants;
        this.toolPolicy = toolPolicy;
        this.tenantPolicy = tenantPolicy;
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

    private boolean canManageApprovals() {
        return AuthContext.get() != null && AuthContext.get().getUserId() != null && "admin".equals(tenantPolicy.chatRole(props.getDemo().isEnabled()))
                && tenantPolicy.writeAllowed(com.kawa.ai.tenant.TenantContext.get());
    }

    @GetMapping("/approvals")
    public R<List<Map<String, Object>>> approvals() {
        if (!canManageApprovals()) return R.error(403, "需要当前租户的管理员审批权限");
        List<Map<String, Object>> out = new ArrayList<>();
        for (ApprovalStore.Pending p : approvals.list()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("sessionId", p.getSessionId());
            m.put("tool", p.getTool());
            m.put("args", p.getArgs());
            m.put("role", p.getRole());
            m.put("createdAt", p.getCreatedAt());
            m.put("state", p.getState().name());
            out.add(m);
        }
        return R.ok(out);
    }

    @PostMapping("/approvals/{id}/approve")
    public R<Map<String, Object>> approve(@PathVariable String id) {
        if (!canManageApprovals()) return R.error(403, "需要当前租户的管理员审批权限");
        ApprovalStore.Pending p = approvals.get(id);
        if (p == null) return R.error(404, "审批单不存在");
        if (p.getState() != ApprovalStore.State.PENDING) return approvalStatus(p);

        AgentTool tool = governor.findToolForApproval(p.getTool()).orElse(null);
        if (tool == null || !tool.writeOperation()) return R.error(409, "审批工具当前不可用");
        AuthUser actor = authStore.getByReference(p.getActorSessionRef());
        String tenant = TenantContext.get();
        if (actor == null || actor.getUserId() == null || !actor.getUserId().equals(p.getActorId())
                || (!TenantContext.DEFAULT_TENANT.equals(tenant) && !tenants.isMember(tenant, actor.getUserId()))
                || (tool.requiresLogin() && (actor.getTripToken() == null || actor.getTripToken().isEmpty()))
                || toolPolicy.level(tenantPolicy.effectiveRole(tenant, actor.getRole())) < toolPolicy.level(tool.requiredRole())) {
            return R.error(403, "申请人的会话或权限已失效，请重新确认");
        }
        JsonNode args;
        try {
            args = mapper.readTree(p.getArgs());
        } catch (Exception e) {
            return R.error(409, "审批参数无效");
        }
        AuthUser approver = AuthContext.get();
        if (!approvals.claim(id, approver.getUserId())) return approvalStatus(approvals.get(id));

        ToolOutcome outcome;
        try {
            AuthContext.set(actor);
            outcome = ApprovalExecution.run(id, () -> governor.executeDirect(p.getTool(), args));
        } catch (RuntimeException e) {
            log.error("审批执行结果未知 id={}", id, e);
            outcome = ToolOutcome.error("审批执行结果未知，请核对下游");
        } finally {
            AuthContext.set(approver);
        }
        approvals.finish(id, !outcome.isError(), outcome.getText());
        return approvalStatus(approvals.get(id));
    }

    private R<Map<String, Object>> approvalStatus(ApprovalStore.Pending p) {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean done = p.getState() == ApprovalStore.State.SUCCEEDED;
        m.put("approved", done);
        m.put("state", p.getState().name());
        m.put("tool", p.getTool());
        m.put("result", p.getResult());
        return done ? R.ok(m) : R.error(409, "审批状态：" + p.getState() + "；不会重复执行", m);
    }

    @PostMapping("/approvals/{id}/reject")
    public R<Map<String, Object>> reject(@PathVariable String id) {
        if (!canManageApprovals()) return R.error(403, "需要当前租户的管理员审批权限");
        if (!approvals.reject(id, AuthContext.get().getUserId())) return R.error(409, "审批单不存在或已处理");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("approved", false);
        m.put("state", ApprovalStore.State.REJECTED.name());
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

    @GetMapping("/eval/history")
    public R<List<Map<String, Object>>> evalHistory(@RequestParam(defaultValue = "10") int limit) {
        return R.ok(eval.history(limit));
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
