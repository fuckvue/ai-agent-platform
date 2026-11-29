package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.auth.AuthContext;
import com.kawa.ai.auth.AuthUser;
import com.kawa.ai.llm.ChatModel;
import com.kawa.ai.llm.LlmCompletion;
import com.kawa.ai.llm.LlmMessage;
import com.kawa.ai.llm.LlmToolCall;
import com.kawa.ai.tenant.TenantContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 子 Agent：把「一个独立子任务」外包给一个受限 Agent 去跑。
 *
 * <p>这是上下文工程（context engineering）的核心手段：主 Agent 只保留任务计划与结论，
 * 子 Agent 在自己的对话上下文里消化原始工具输出（日志、文档、报文），
 * <b>只把结论回传</b>，主上下文不会被中间过程污染。
 *
 * <p>约束：
 * <ul>
 *   <li>只暴露只读工具，写操作一律不可见；</li>
 *   <li>最多 3 轮工具调用，整体 20 秒超时；</li>
 *   <li>子 Agent 不能再派生子 Agent（防递归）；</li>
 *   <li>继承当前登录态与租户，子 Agent 查数据受同样的权限约束。</li>
 * </ul>
 */
@Slf4j
@Component
public class SubAgentTool implements AgentTool {

    private static final int MAX_ROUNDS = 3;
    private static final long TIMEOUT_MS = 20_000L;
    private static final int TOOL_OUTPUT_LIMIT = 1500;

    /** 防止子 Agent 再派生子 Agent */
    private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);

    private final ToolRegistry registry;
    private final List<ChatModel> models;

    public SubAgentTool(@Lazy ToolRegistry registry, List<ChatModel> models) {
        this.registry = registry;
        this.models = models;
    }

    @Override
    public String domain() {
        return "*";
    }

    @Override
    public String name() {
        return "spawn_subagent";
    }

    @Override
    public String description() {
        return "把一个独立子任务外包给子 Agent 执行（只读工具、最多 3 轮、20 秒超时）。"
                + "适用场景：问题里有 2 个以上互不依赖的子问题（如「查车辆版本」和「查故障码定义」），"
                + "或某个子问题需要反复检索、会把大量原始日志/文档灌进上下文时。"
                + "子 Agent 只回传结论，不回传中间过程。简单单步问题不要调用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.str(schema, "task", "要交给子 Agent 的具体任务描述，需自包含（子 Agent 看不到主对话历史）");
        return Schemas.required(schema, "task");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String task = args.path("task").asText("").trim();
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("task", task);

        if (task.isEmpty()) {
            root.put("text", "子任务为空。");
            return ToolOutcome.of(root);
        }
        if (DEPTH.get() > 0) {
            root.put("text", "不支持嵌套派生：子 Agent 内不能再调用 spawn_subagent。");
            return ToolOutcome.of(root);
        }
        ChatModel model = firstAvailable();
        if (model == null) {
            root.put("text", "没有可用的大模型，无法派生子 Agent。");
            return ToolOutcome.of(root);
        }

        // 只给只读工具，且排除自己
        List<AgentTool> readonly = registry.all().stream()
                .filter(t -> !t.writeOperation() && !name().equals(t.name()))
                .collect(Collectors.toList());
        Set<String> readNames = readonly.stream().map(AgentTool::name).collect(Collectors.toSet());
        List<com.kawa.ai.llm.LlmToolSpec> specs = readonly.stream()
                .map(t -> new com.kawa.ai.llm.LlmToolSpec(t.name(), t.description(), t.inputSchema()))
                .collect(Collectors.toList());

        List<LlmMessage> messages = new ArrayList<>();
        messages.add(LlmMessage.system("你是子 Agent。只完成下面这一个子任务：可以调用只读工具查数据，"
                + "最多 " + MAX_ROUNDS + " 轮；最后用一段话给结论，不要反问、不要复述原始日志。"));
        messages.add(LlmMessage.user(task));

        // 继承主 Agent 的登录态与租户，子 Agent 查数据受同样权限约束
        AuthUser auth = AuthContext.get();
        String tenant = TenantContext.get();
        int rounds = 0;
        int toolCalls = 0;
        long charsDigested = 0;
        long start = System.currentTimeMillis();
        String answer = null;
        Set<String> usedTools = new LinkedHashSet<>();

        DEPTH.set(DEPTH.get() + 1);
        try {
            AuthContext.set(auth);
            TenantContext.set(tenant);
            while (rounds < MAX_ROUNDS && answer == null && System.currentTimeMillis() - start < TIMEOUT_MS) {
                rounds++;
                LlmCompletion c = model.complete(messages, specs);
                if (c == null) {
                    break;
                }
                if (!c.hasToolCalls()) {
                    answer = c.getContent();
                    break;
                }
                messages.add(LlmMessage.builder().role("assistant")
                        .content(c.getContent()).toolCalls(c.getToolCalls()).build());
                for (LlmToolCall call : c.getToolCalls()) {
                    toolCalls++;
                    usedTools.add(call.getName());
                    ToolOutcome outcome = readNames.contains(call.getName())
                            ? registry.invoke(call.getName(), call.parseArguments(Json.MAPPER))
                            : ToolOutcome.error("子 Agent 不允许调用此工具");
                    String text = truncate(outcome.getText(), TOOL_OUTPUT_LIMIT);
                    charsDigested += text.length();
                    messages.add(LlmMessage.tool(call.getId(), call.getName(), text));
                }
            }
        } catch (Exception e) {
            log.warn("子 Agent 执行失败: {}", e.getMessage());
        } finally {
            AuthContext.set(auth);
            TenantContext.set(tenant);
            DEPTH.set(DEPTH.get() - 1);
        }

        long elapsed = System.currentTimeMillis() - start;
        if (answer == null || answer.trim().isEmpty()) {
            answer = "子 Agent 没有得出结论。";
        }

        // 只回传结论 + 极简元信息，中间过程（原始工具输出）全部留在子上下文里
        String summary = "子 Agent 结论：" + answer
                + "\n（子 Agent 内部执行 " + rounds + " 轮 / " + toolCalls + " 次工具调用，消化 "
                + charsDigested + " 字符原始输出，仅回传 " + answer.length() + " 字符结论）";
        root.put("text", summary);
        root.put("rounds", rounds);
        root.put("toolCalls", toolCalls);
        root.put("charsDigested", charsDigested);
        root.put("charsReturned", answer.length());
        root.put("elapsedMs", elapsed);
        root.put("usedTools", String.join(",", usedTools));

        log.info("子 Agent 完成：轮次={} 工具={} 消化={}字符 回传={}字符 耗时={}ms 任务={}",
                rounds, usedTools, charsDigested, answer.length(), elapsed,
                task.length() > 40 ? task.substring(0, 40) + "…" : task);
        return ToolOutcome.of(root);
    }

    private ChatModel firstAvailable() {
        for (ChatModel m : models) {
            if (m.available() && !"rule-based-fallback".equals(m.name())) {
                return m;
            }
        }
        return null;
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
