package com.kawa.ai.llm;

import com.kawa.ai.domain.DomainRuntime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 规则引擎：没有大模型 key 时的兜底实现。
 *
 * <p>它不做语义理解，只做两件事：
 * <ol>
 *   <li>按关键词/正则挑工具（不同领域挑不同工具）；</li>
 *   <li>把工具返回的 {@code text} 拼成答案。</li>
 * </ol>
 *
 * <p>所以即使没有 key，Agent 循环、工具调用、引用这些链路也都能跑通，只是回答不够"会说人话"。
 */
public class RuleBasedChatModel implements ChatModel {

    private static final Pattern FAULT_CODE = Pattern.compile("\\b([Ee]\\d{3,5})\\b");
    private static final Pattern VIN = Pattern.compile("\\b([A-HJ-NPR-Z0-9]{17})\\b");
    private static final Pattern TASK_ID = Pattern.compile("\\b(T\\d{8,12})\\b");

    private final ObjectMapper mapper;
    private final AiProperties props;

    public RuleBasedChatModel(ObjectMapper mapper, AiProperties props) {
        this.mapper = mapper;
        this.props = props;
    }

    @Override
    public String name() {
        return "rule-based-fallback";
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public LlmCompletion complete(List<LlmMessage> messages, List<LlmToolSpec> tools) {
        String question = lastUserQuestion(messages);
        List<LlmMessage> results = toolMessagesAfterLastUser(messages);
        if (results.isEmpty()) {
            // 还没调过工具：先规划一轮
            List<LlmToolCall> calls = plan(question);
            if (calls.isEmpty()) {
                return LlmCompletion.ofText("请把问题描述得具体一些，例如带上故障码、VIN 或想查的关键词。");
            }
            return LlmCompletion.ofTools(calls);
        }
        return LlmCompletion.ofText(compose(question, results));
    }

    // ------------------------------------------------------------------ 规划

    private List<LlmToolCall> plan(String question) {
        List<LlmToolCall> calls = new ArrayList<>();
        String q = question == null ? "" : question.trim();
        String domain = DomainRuntime.normalize(props.getDomain());
        if (q.isEmpty()) {
            q = "ota".equals(domain) ? "OTA 升级失败" : "文档内容";
        }

        if (containsAny(q, "有哪些文档", "导入了", "上传了", "文档列表", "知识库有什么")) {
            calls.add(call("list_documents", "{}"));
            return calls;
        }

        if ("ota".equals(domain)) {
            Matcher fc = FAULT_CODE.matcher(q);
            Matcher vin = VIN.matcher(q.toUpperCase());
            Matcher task = TASK_ID.matcher(q.toUpperCase());
            if (fc.find()) {
                calls.add(call("query_fault_code", "{\"code\":\"" + fc.group(1).toUpperCase() + "\"}"));
            }
            if (task.find()) {
                calls.add(call("query_ota_task", "{\"taskId\":\"" + task.group(1).toUpperCase() + "\"}"));
            } else if (vin.find()) {
                calls.add(call("get_vehicle_info", "{\"vin\":\"" + vin.group(1).toUpperCase() + "\"}"));
            }
            if (containsAny(q, "整体", "多少", "失败率", "概览", "统计")) {
                calls.add(call("ota_overview", "{}"));
            }
            if (calls.isEmpty()) {
                calls.add(call("search_knowledge_base", "{\"query\":" + quote(q) + ",\"topK\":5}"));
                calls.add(call("search_ota_knowledge", "{\"query\":" + quote(q) + ",\"topK\":5}"));
            }
            return calls;
        }

        if ("doc".equals(domain)) {
            if (containsAny(q, "有哪些文档", "导入了", "文档列表", "知识库有什么")) {
                calls.add(call("list_documents", "{}"));
            } else {
                calls.add(call("search_knowledge_base", "{\"query\":" + quote(q) + ",\"topK\":6}"));
            }
            return calls;
        }

        calls.add(call("search_knowledge", "{\"query\":" + quote(q) + ",\"topK\":5}"));
        return calls;
    }

    private LlmToolCall call(String name, String argsJson) {
        return LlmToolCall.builder().id("rule_" + name + "_" + System.nanoTime()).name(name).arguments(argsJson).build();
    }

    // ------------------------------------------------------------------ 拼答案

    private String compose(String question, List<LlmMessage> toolMessages) {
        StringBuilder sb = new StringBuilder();
        for (LlmMessage m : toolMessages) {
            JsonNode node = parse(m.getContent());
            if (node == null) {
                continue;
            }
            if (node.hasNonNull("text")) {
                String text = node.get("text").asText();
                if (text != null && !text.trim().isEmpty()) {
                    sb.append(text.trim()).append("\n\n");
                }
            }
        }
        if (sb.length() == 0) {
            return "没有查到和「" + question + "」相关的内容。\n"
                    + "可以换个说法，或者提供更具体的信息（故障码 / VIN / 文档里的关键词）。\n"
                    + "（当前是规则引擎兜底模式，配置 DEEPSEEK_API_KEY 后回答会更完整。）";
        }
        sb.append("（当前为规则引擎兜底模式：以上内容直接来自工具返回，未经过大模型润色。"
                + "配置 DEEPSEEK_API_KEY 后可获得完整分析。）");
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------ 工具

    private JsonNode parse(String json) {
        if (json == null) {
            return null;
        }
        try {
            return mapper.readTree(json);
        } catch (Exception e) {
            return null;
        }
    }

    private static String quote(String s) {
        try {
            return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        } catch (Exception e) {
            return "\"\"";
        }
    }

    private static String lastUserQuestion(List<LlmMessage> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if ("user".equals(messages.get(i).getRole())) {
                return messages.get(i).getContent();
            }
        }
        return "";
    }

    private static List<LlmMessage> toolMessagesAfterLastUser(List<LlmMessage> messages) {
        List<LlmMessage> out = new ArrayList<>();
        int start = 0;
        for (int i = messages.size() - 1; i >= 0; i--) {
            if ("user".equals(messages.get(i).getRole())) {
                start = i + 1;
                break;
            }
        }
        for (int i = start; i < messages.size(); i++) {
            if ("tool".equals(messages.get(i).getRole())) {
                out.add(messages.get(i));
            }
        }
        return out;
    }

    private static boolean containsAny(String text, String... words) {
        if (text == null) {
            return false;
        }
        for (String w : words) {
            if (text.contains(w)) {
                return true;
            }
        }
        return false;
    }
}
