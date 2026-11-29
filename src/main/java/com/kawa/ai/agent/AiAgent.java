package com.kawa.ai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.llm.ChatModel;
import com.kawa.ai.llm.LlmCompletion;
import com.kawa.ai.llm.LlmMessage;
import com.kawa.ai.llm.LlmToolCall;
import com.kawa.ai.llm.OpenAiChatModel;
import com.kawa.ai.llm.RuleBasedChatModel;
import com.kawa.ai.llm.StreamCallback;
import com.kawa.ai.tool.Citation;
import com.kawa.ai.tool.ToolOutcome;
import com.kawa.ai.tool.ToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Agent 编排核心：ReAct 式的「模型 -> 工具 -> 模型」循环。
 *
 * <pre>
 *   用户问题
 *      │
 *      ▼
 *   拼系统提示词 + 会话历史 ──▶ 模型(带 tools，流式)
 *      │                              │
 *      │              有 tool_calls ──┴──▶ 执行工具(检索/查库) ──▶ 结果回填 ──┐
 *      │                                                                    │
 *      └──────────────── 没有 tool_calls，边生成边推给前端 ◀─────────────────┘
 * </pre>
 *
 * 大模型不可用时自动切到 {@link RuleBasedChatModel}，工具链和 RAG 检索逻辑完全一致。
 */
@Slf4j
@Service
public class AiAgent {

    private final ToolRegistry registry;
    private final OpenAiChatModel primaryModel;
    private final RuleBasedChatModel fallbackModel;
    private final AiProperties props;
    private final ObjectMapper mapper;
    private final ConversationMemory memory;
    private final ChatLogRepository chatLog;
    private final com.kawa.ai.governance.ToolGovernor governor;
    private final com.kawa.ai.governance.ToolPolicy policy;
    private final com.kawa.ai.governance.InputGuard inputGuard;
    private final com.kawa.ai.governance.OutputGuard outputGuard;
    private final com.kawa.ai.governance.Planner planner;
    private final com.kawa.ai.tenant.TenantPolicy tenantPolicy;
    private final com.kawa.ai.skill.SkillRegistry skillRegistry;

    public AiAgent(ToolRegistry registry,
                       OpenAiChatModel primaryModel,
                       RuleBasedChatModel fallbackModel,
                       AiProperties props,
                       ObjectMapper mapper,
                       ConversationMemory memory,
                       ChatLogRepository chatLog,
                       com.kawa.ai.governance.ToolGovernor governor,
                       com.kawa.ai.governance.ToolPolicy policy,
                       com.kawa.ai.governance.InputGuard inputGuard,
                       com.kawa.ai.governance.OutputGuard outputGuard,
                       com.kawa.ai.governance.Planner planner,
                       com.kawa.ai.tenant.TenantPolicy tenantPolicy,
                       com.kawa.ai.skill.SkillRegistry skillRegistry) {
        this.registry = registry;
        this.primaryModel = primaryModel;
        this.fallbackModel = fallbackModel;
        this.props = props;
        this.mapper = mapper;
        this.memory = memory;
        this.chatLog = chatLog;
        this.governor = governor;
        this.policy = policy;
        this.inputGuard = inputGuard;
        this.outputGuard = outputGuard;
        this.planner = planner;
        this.tenantPolicy = tenantPolicy;
        this.skillRegistry = skillRegistry;
    }

    /** 一次性返回（给 curl / MCP 用） */
    public AgentAnswer chat(String sessionId, String question) {
        return chat(sessionId, question, false);
    }

    /** 带联网搜索开关的一次性问答 */
    public AgentAnswer chat(String sessionId, String question, boolean webSearch) {
        return chat(sessionId, question, webSearch, null);
    }

    /** 一次性问答（带角色） */
    public AgentAnswer chat(String sessionId, String question, boolean webSearch, String role) {
        AtomicReference<AgentAnswer> ref = new AtomicReference<>();
        chatStream(sessionId, question, webSearch, role, new AgentStreamListener() {
            @Override
            public void onDone(AgentAnswer answer) {
                ref.set(answer);
            }
        });
        AgentAnswer answer = ref.get();
        return answer != null ? answer : AgentAnswer.builder()
                .sessionId(sessionId).answer("抱歉，服务没有返回结果。").model("none")
                .fallback(true).costMs(0).toolCalls(new ArrayList<>()).citations(new ArrayList<>()).build();
    }

    /** 不带会话记忆的一次问答（给 MCP / 单次调用用） */
    public AgentAnswer ask(String question) {
        return chat("mcp-" + UUID.randomUUID(), question);
    }

    /**
     * 流式问答：模型边生成边通过 listener 回调，工具调用过程也会回调。
     */
    public void chatStream(String sessionId, String question, AgentStreamListener listener) {
        chatStream(sessionId, question, false, listener);
    }

    /** 流式问答（带联网搜索开关）：webSearch=true 时引导模型先联网再回答 */
    public void chatStream(String sessionId, String question, boolean webSearch, AgentStreamListener listener) {
        chatStream(sessionId, question, webSearch, null, listener);
    }

    /** 带角色（viewer/operator/admin）的流式问答，用于工具权限控制 */
    public void chatStream(String sessionId, String question, boolean webSearch, String role,
                           AgentStreamListener listener) {
        long begin = System.currentTimeMillis();
        String sid = (sessionId == null || sessionId.trim().isEmpty()) ? UUID.randomUUID().toString() : sessionId.trim();
        String q = question == null ? "" : question.trim();

        String requestedRole = (role == null || role.trim().isEmpty())
                ? props.getGovernance().getDefaultRole() : role.trim();
        // 已登录：角色由 trip_user.level 决定，完全不信任前端传的 role
        com.kawa.ai.auth.AuthUser authUser = com.kawa.ai.auth.AuthContext.get();
        if (authUser != null && authUser.getRole() != null && !authUser.getRole().isEmpty()) {
            requestedRole = authUser.getRole();
        }
        // 公网演示：一律只读，不信任前端传的角色
        if (props.getDemo().isEnabled()) {
            requestedRole = "viewer";
        }
        // 租户可以限制最高角色（比如 demo 租户最多到 operator）
        String roleName = tenantPolicy.effectiveRole(com.kawa.ai.tenant.TenantContext.get(), requestedRole);
        com.kawa.ai.governance.InputGuard.Check chk = inputGuard.check(q);
        if (!chk.isAllowed()) {
            AgentAnswer blocked = AgentAnswer.builder().sessionId(sid)
                    .answer("⚠️ " + chk.getReason())
                    .model("guard").fallback(true).costMs(0)
                    .toolCalls(new ArrayList<>()).citations(new ArrayList<>()).build();
            listener.onDone(blocked);
            return;
        }
        q = chk.getText();

        if (q.isEmpty()) {
            AgentAnswer empty = AgentAnswer.builder().sessionId(sid).answer("请输入你想问的旅行问题～")
                    .model("none").fallback(true).costMs(0).toolCalls(new ArrayList<>())
                    .citations(new ArrayList<>()).build();
            listener.onDone(empty);
            return;
        }

        // 旅游业务必须先登录（账号来自 trip_user）
        if ("trip".equalsIgnoreCase(com.kawa.ai.domain.DomainRuntime.get())
                && !com.kawa.ai.auth.AuthContext.isLoggedIn()) {
            AgentAnswer needLogin = AgentAnswer.builder().sessionId(sid)
                    .answer("请先登录再使用旅游业务。\n\n点右上角「登录」，用旅游网站账号登录即可"
                            + "（查询攻略、发游记、写评论、后台审核都要求登录）。")
                    .model("auth").fallback(true).costMs(0)
                    .toolCalls(new ArrayList<>()).citations(new ArrayList<>()).build();
            listener.onDone(needLogin);
            return;
        }

        List<LlmMessage> messages = new ArrayList<>();
        String systemPrompt = props.getPersonas().getOrDefault(com.kawa.ai.domain.DomainRuntime.get(),
                props.getLlm().getSystemPrompt());
        if (webSearch) {
            systemPrompt += "\n\n【本轮已开启联网搜索】"
                    + "1) 先检索知识库；知识库没有覆盖、或问题涉及最新版本/时效性信息时，调用 web_search；"
                    + "2) 搜索摘要通常足够，只有摘要明显不足时才调用 fetch_web_page，最多抓 1 个页面；"
                    + "3) 工具调用不要超过 4 次，拿到足够信息就立刻给结论，末尾列出引用的 URL。";
        }
        // 登录身份：让模型知道当前是谁、能做什么
        com.kawa.ai.auth.AuthUser curUser = com.kawa.ai.auth.AuthContext.get();
        if (curUser != null) {
            StringBuilder who = new StringBuilder("\n\n【当前登录用户】");
            who.append(curUser.getNickname() == null ? curUser.getPhone() : curUser.getNickname());
            who.append("（level=").append(curUser.getLevel()).append("，角色=").append(curUser.getRole()).append("）\n");
            if ("admin".equals(curUser.getRole())) {
                who.append("权限：查攻略、发游记、写评论、审核、删除游记，以及创建/删除用户。\n");
            } else if ("operator".equals(curUser.getRole())) {
                who.append("权限：查攻略、发游记、写评论、审核、删除游记（不能管理用户）。\n");
            } else {
                who.append("权限：查攻略、发游记、删除自己写的游记；不能写评论、不能审核、不能删别人的。\n");
            }
            who.append("涉及自己写的内容时用 trip_my_travel（list/delete），不要用 trip_admin。");
            systemPrompt += who.toString();
        }

        // 技能索引：需要按流程办事时先 load_skill
        String skillIndex = skillRegistry.indexText();
        if (!skillIndex.isEmpty()) {
            systemPrompt += "\n\n" + skillIndex;
        }

        // 任务规划：先拆步骤，再交给循环执行
        java.util.List<String> planSteps = planner.plan(q);
        if (!planSteps.isEmpty()) {
            StringBuilder planText = new StringBuilder("\n\n【执行计划】按以下步骤处理，不需要的步骤可跳过：\n");
            for (int i = 0; i < planSteps.size(); i++) {
                planText.append(i + 1).append(". ").append(planSteps.get(i)).append('\n');
            }
            systemPrompt += planText.toString();
        }
        messages.add(LlmMessage.system(systemPrompt));
        messages.addAll(memory.get(sid));
        messages.add(LlmMessage.user(q));

        List<ToolInvocation> trace = new ArrayList<>();
        List<Citation> citations = new ArrayList<>();
        String answer = null;
        ChatModel active = primaryModel.available() ? primaryModel : fallbackModel;
        boolean primaryFailed = !primaryModel.available();
        listener.onMeta(sid, active.name(), primaryFailed);

        int maxRounds = Math.max(1, props.getLlm().getMaxToolRounds());
        // 单次问答的工具调用总预算：模型容易「搜一次再抓五个页面」停不下来，用完就强制它总结
        int maxTotalCalls = Math.max(3, props.getLlm().getMaxToolsPerRound() * 2);
        int totalToolCalls = 0;
        java.util.List<String> pendingApprovals = new ArrayList<>();
        for (int round = 0; round < maxRounds && answer == null; round++) {
            LlmCompletion completion;
            StringBuilder roundText = new StringBuilder();
            StreamCallback callback = text -> {
                roundText.append(text);
                listener.onDelta(text);
            };
            try {
                completion = active.stream(messages, registry.specs(t -> policy.allowed(t, roleName)), callback);
            } catch (Exception e) {
                log.warn("大模型调用失败，改用规则引擎兜底: {}", e.getMessage());
                if (roundText.length() > 0) {
                    listener.onReset();
                }
                active = fallbackModel;
                primaryFailed = true;
                listener.onMeta(sid, active.name(), true);
                completion = fallbackModel.stream(messages, registry.specs(t -> policy.allowed(t, roleName)), callback);
            }

            if (!completion.hasToolCalls()) {
                answer = completion.getContent();
                break;
            }

            // 这一轮其实是工具调用，前面若已经推了文本就作废
            if (roundText.length() > 0) {
                listener.onReset();
            }

            messages.add(LlmMessage.builder()
                    .role("assistant")
                    .content(completion.getContent())
                    .toolCalls(completion.getToolCalls())
                    .build());

            int budget = Math.max(1, props.getLlm().getMaxToolsPerRound());
            int used = 0;
            for (LlmToolCall call : completion.getToolCalls()) {
                // 总预算用完，或单轮调用过头：都直接拒绝执行，逼模型回到总结
                boolean overTotal = totalToolCalls >= maxTotalCalls;
                boolean overRound = used >= budget;
                used++;
                if (overTotal || overRound) {
                    messages.add(LlmMessage.tool(call.getId(), call.getName(), overTotal
                            ? "（工具调用总次数已用完，未执行。请基于已有信息直接回答。）"
                            : "（本轮工具调用已达上限，未执行。请基于已有结果直接回答。）"));
                    continue;
                }
                long t0 = System.currentTimeMillis();
                totalToolCalls++;
                com.kawa.ai.governance.ToolGovernor.Result gr =
                        governor.invoke(call.getName(), call.parseArguments(mapper), roleName, sid);
                if (gr.isPending()) {
                    pendingApprovals.add(gr.getApprovalId());
                    ToolInvocation inv = new ToolInvocation(call.getName(), call.getArguments(),
                            "需要人工审批", false, System.currentTimeMillis() - t0);
                    trace.add(inv);
                    listener.onTool(inv);
                    messages.add(LlmMessage.tool(call.getId(), call.getName(),
                            "（该操作需要人工审批，已提交审批单 " + gr.getApprovalId() + "，请告知用户等待审批。）"));
                    continue;
                }
                ToolOutcome outcome = gr.getOutcome();
                long cost = System.currentTimeMillis() - t0;
                String text = outcome.getText();
                ToolInvocation invocation = new ToolInvocation(call.getName(), call.getArguments(),
                        truncate(text, 1200), outcome.isError(), cost);
                trace.add(invocation);
                citations.addAll(outcome.getCitations());
                listener.onTool(invocation);
                messages.add(LlmMessage.tool(call.getId(), call.getName(),
                        truncate(text, props.getAgent().getMaxToolResultChars())));
            }
            if (totalToolCalls >= maxTotalCalls) {
                messages.add(LlmMessage.system("【系统】本轮工具调用次数已用完，请立即基于上面已经拿到的信息给出最终回答，"
                        + "不要再调用任何工具；信息不足就说明不足。"));
            }
        }

        // 轮次用尽还没给答案：让规则引擎基于已拿到的工具结果做最后一次总结
        if (answer == null || answer.trim().isEmpty()) {
            try {
                if (answer == null) {
                    listener.onReset();
                }
                // 先让大模型「不带工具」总结一次，避免直接把工具原文当答案
                if (active == primaryModel && primaryModel.available()) {
                    try {
                        LlmCompletion forced = primaryModel.complete(messages, java.util.Collections.emptyList());
                        if (forced != null && forced.getContent() != null && !forced.getContent().trim().isEmpty()) {
                            answer = forced.getContent();
                            listener.onDelta(answer);
                        }
                    } catch (Exception ignored) {
                        // 下面用规则引擎兜底
                    }
                }
                if (answer == null || answer.trim().isEmpty()) {
                    answer = fallbackModel.complete(messages, registry.specs()).getContent();
                }
                if (answer != null && !answer.isEmpty()) {
                    listener.onDelta(answer);
                }
            } catch (Exception e) {
                log.warn("兜底总结失败: {}", e.getMessage());
            }
        }
        if (answer == null || answer.trim().isEmpty()) {
            answer = "抱歉，这次没能得出结论。可以换个说法再问一次，或者直接看「攻略榜单」。";
            listener.onDelta(answer);
        }

        long cost = System.currentTimeMillis() - begin;
        boolean fallback = primaryFailed;
        String modelName = fallback ? fallbackModel.name() : primaryModel.name();

        if (!pendingApprovals.isEmpty()) {
            answer = "⚠️ 有 " + pendingApprovals.size() + " 个写操作等待审批（审批单 "
                    + String.join("、", pendingApprovals) + "）。\n审批通过后重新提问即可继续。\n\n" + answer;
            listener.onDelta(answer);
        }
        answer = outputGuard.sanitize(answer);
        memory.append(sid, q, answer);
        chatLog.save(sid, q, answer, trace, citations, modelName, cost);

        AgentAnswer result = AgentAnswer.builder()
                .sessionId(sid)
                .answer(answer)
                .model(modelName)
                .fallback(fallback)
                .costMs(cost)
                .toolCalls(trace)
                .citations(dedupe(citations))
                .build();
        listener.onDone(result);
    }

    private static List<Citation> dedupe(List<Citation> raw) {
        Map<String, Citation> map = new LinkedHashMap<>();
        for (Citation c : raw) {
            if (c == null) {
                continue;
            }
            String key = c.getDocType() + "#" + c.getSourceId() + "#" + c.getTitle();
            map.putIfAbsent(key, c);
        }
        return new ArrayList<>(map.values());
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max) + "…(已截断)";
    }
}
