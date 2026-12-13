package com.kawa.ai.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容的 Chat Completions 客户端（DeepSeek / Qwen / Ollama 都走这套协议）。
 *
 * <p>同时支持普通调用和 SSE 流式调用：流式时把每个 delta 回调出去，供前端逐字显示。
 */
@Slf4j
public class OpenAiChatModel implements ChatModel {

    private final AiProperties.Llm cfg;
    private final ObjectMapper mapper;

    public OpenAiChatModel(AiProperties.Llm cfg, ObjectMapper mapper) {
        this.cfg = cfg;
        this.mapper = mapper;
    }

    @Override
    public String name() {
        return "openai-compatible:" + cfg.getModel();
    }

    @Override
    public boolean available() {
        return cfg.isEnabled() && cfg.getApiKey() != null && !cfg.getApiKey().trim().isEmpty();
    }

    @Override
    public LlmCompletion complete(List<LlmMessage> messages, List<LlmToolSpec> tools) {
        try {
            String resp = post(buildBody(messages, tools, false));
            return parse(resp);
        } catch (Exception e) {
            throw new IllegalStateException("调用大模型失败: " + e.getMessage(), e);
        }
    }

    @Override
    public LlmCompletion stream(List<LlmMessage> messages, List<LlmToolSpec> tools, StreamCallback callback) {
        try {
            HttpURLConnection conn = openConnection();
            try (OutputStream os = conn.getOutputStream()) {
                os.write(buildBody(messages, tools, true).getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            if (code >= 400) {
                throw new IllegalStateException("HTTP " + code + " " + read(conn.getErrorStream()));
            }
            return parseStream(conn.getInputStream(), callback);
        } catch (Exception e) {
            throw new IllegalStateException("调用大模型（流式）失败: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ 请求

    private String buildBody(List<LlmMessage> messages, List<LlmToolSpec> tools, boolean stream) {
        ObjectNode body = mapper.createObjectNode();
        body.put("model", cfg.getModel());
        body.put("stream", stream);
        body.put("temperature", cfg.getTemperature());
        body.put("max_tokens", cfg.getMaxTokens());

        ArrayNode msgArr = body.putArray("messages");
        for (LlmMessage m : messages) {
            msgArr.add(toJson(m));
        }
        if (tools != null && !tools.isEmpty()) {
            ArrayNode toolArr = body.putArray("tools");
            for (LlmToolSpec spec : tools) {
                ObjectNode t = toolArr.addObject();
                t.put("type", "function");
                ObjectNode fn = t.putObject("function");
                fn.put("name", spec.getName());
                fn.put("description", spec.getDescription());
                fn.set("parameters", spec.getInputSchema());
            }
            body.put("tool_choice", "auto");
        }
        return body.toString();
    }

    private ObjectNode toJson(LlmMessage m) {
        ObjectNode n = mapper.createObjectNode();
        n.put("role", m.getRole());
        if (m.getImageUrl() != null) {
            ArrayNode parts = n.putArray("content");
            ObjectNode text = parts.addObject();
            text.put("type", "text");
            text.put("text", m.getContent() == null ? "请识别图片内容并回答用户问题。" : m.getContent());
            ObjectNode image = parts.addObject();
            image.put("type", "image_url");
            image.putObject("image_url").put("url", m.getImageUrl());
        } else if (m.getContent() != null) {
            n.put("content", m.getContent());
        }
        if (m.getToolCalls() != null && !m.getToolCalls().isEmpty()) {
            ArrayNode arr = n.putArray("tool_calls");
            for (LlmToolCall c : m.getToolCalls()) {
                ObjectNode t = arr.addObject();
                t.put("id", c.getId());
                t.put("type", "function");
                ObjectNode fn = t.putObject("function");
                fn.put("name", c.getName());
                fn.put("arguments", c.getArguments() == null ? "{}" : c.getArguments());
            }
        }
        if (m.getToolCallId() != null) {
            n.put("tool_call_id", m.getToolCallId());
        }
        return n;
    }

    // ------------------------------------------------------------------ 响应

    private LlmCompletion parse(String resp) throws Exception {
        JsonNode root = mapper.readTree(resp);
        JsonNode error = root.get("error");
        if (error != null && !error.isNull()) {
            throw new IllegalStateException(error.path("message").asText("模型返回错误"));
        }
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.size() == 0) {
            throw new IllegalStateException("模型返回没有 choices: " + resp);
        }
        JsonNode choice = choices.get(0);
        JsonNode message = choice.path("message");
        String content = message.hasNonNull("content") ? message.get("content").asText() : null;
        List<LlmToolCall> calls = new ArrayList<>();
        JsonNode toolCalls = message.path("tool_calls");
        if (toolCalls.isArray()) {
            for (JsonNode tc : toolCalls) {
                String id = tc.path("id").asText("call_" + calls.size());
                JsonNode fn = tc.path("function");
                String args = fn.hasNonNull("arguments")
                        ? (fn.get("arguments").isTextual() ? fn.get("arguments").asText() : fn.get("arguments").toString())
                        : "{}";
                calls.add(LlmToolCall.builder().id(id).name(fn.path("name").asText("")).arguments(args).build());
            }
        }
        String finish = choice.path("finish_reason").asText("stop");
        return LlmCompletion.builder().content(content).toolCalls(calls).finishReason(finish).build();
    }

    /**
     * 解析 SSE：每行 {@code data: {...}}，delta 里有 content 就回调，
     * tool_calls 是按 index 分片下发的，需要自己拼接 name / arguments。
     */
    private LlmCompletion parseStream(InputStream is, StreamCallback callback) throws Exception {
        StringBuilder content = new StringBuilder();
        Map<Integer, LlmToolCall> calls = new LinkedHashMap<>();
        String finish = "stop";

        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty() || !line.startsWith("data:")) {
                    continue;
                }
                String data = line.substring(5).trim();
                if ("[DONE]".equals(data)) {
                    break;
                }
                JsonNode node = mapper.readTree(data);
                JsonNode error = node.get("error");
                if (error != null && !error.isNull()) {
                    throw new IllegalStateException(error.path("message").asText("模型返回错误"));
                }
                JsonNode choice = node.path("choices").path(0);
                JsonNode delta = choice.path("delta");

                if (delta.hasNonNull("content")) {
                    String piece = delta.get("content").asText();
                    content.append(piece);
                    if (callback != null) {
                        callback.onDelta(piece);
                    }
                }
                JsonNode toolCalls = delta.path("tool_calls");
                if (toolCalls.isArray()) {
                    for (JsonNode tc : toolCalls) {
                        int idx = tc.path("index").asInt(0);
                        LlmToolCall call = calls.get(idx);
                        if (call == null) {
                            call = LlmToolCall.builder().id("").name("").arguments("").build();
                            calls.put(idx, call);
                        }
                        if (tc.hasNonNull("id")) {
                            call.setId(tc.get("id").asText());
                        }
                        JsonNode fn = tc.path("function");
                        if (fn.hasNonNull("name")) {
                            call.setName(call.getName() + fn.get("name").asText());
                        }
                        if (fn.hasNonNull("arguments")) {
                            call.setArguments(call.getArguments() + fn.get("arguments").asText());
                        }
                    }
                }
                if (choice.hasNonNull("finish_reason")) {
                    finish = choice.get("finish_reason").asText("stop");
                }
            }
        }

        List<LlmToolCall> callList = new ArrayList<>(calls.values());
        for (int i = 0; i < callList.size(); i++) {
            if (callList.get(i).getId() == null || callList.get(i).getId().isEmpty()) {
                callList.get(i).setId("call_" + i);
            }
        }
        return LlmCompletion.builder()
                .content(content.length() == 0 ? null : content.toString())
                .toolCalls(callList)
                .finishReason(finish)
                .build();
    }

    // ------------------------------------------------------------------ HTTP

    private String post(String json) throws Exception {
        HttpURLConnection conn = openConnection();
        try (OutputStream os = conn.getOutputStream()) {
            os.write(json.getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String resp = read(is);
        if (code >= 400) {
            throw new IllegalStateException("HTTP " + code + " " + resp);
        }
        return resp;
    }

    private HttpURLConnection openConnection() throws Exception {
        String url = stripSlash(cfg.getBaseUrl()) + "/chat/completions";
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(10_000);
        conn.setReadTimeout(cfg.getTimeoutSeconds() * 1000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        conn.setRequestProperty("Accept", "text/event-stream");
        if (cfg.getApiKey() != null && !cfg.getApiKey().isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + cfg.getApiKey());
        }
        return conn;
    }

    private static String read(InputStream is) throws Exception {
        if (is == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private static String stripSlash(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }
}
