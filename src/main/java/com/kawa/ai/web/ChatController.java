package com.kawa.ai.web;

import com.kawa.ai.domain.DomainRuntime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.agent.AgentAnswer;
import com.kawa.ai.agent.AgentStreamListener;
import com.kawa.ai.agent.ConversationMemory;
import com.kawa.ai.agent.ToolInvocation;
import com.kawa.ai.agent.AiAgent;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.llm.LlmToolSpec;
import com.kawa.ai.mcp.McpSessions;
import com.kawa.ai.rag.EmbeddingModel;
import com.kawa.ai.rag.RagService;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.ToolRegistry;
import com.kawa.ai.utils.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 对外的聊天与自检接口
 */
@Slf4j
@RestController
@RequestMapping("/ai")
public class ChatController {

    /** SSE 超时时间：一次问答最长 3 分钟 */
    private static final long SSE_TIMEOUT = 180_000L;

    private final com.kawa.ai.tenant.TenantPolicy tenantPolicy;
    private final AiAgent agent;
    private final ConversationMemory memory;
    private final ToolRegistry toolRegistry;
    private final RagService ragService;
    private final EmbeddingModel embeddingModel;
    private final AiProperties props;
    private final McpSessions mcpSessions;
    private final ObjectMapper mapper;
    private final com.kawa.ai.governance.ToolPolicy toolPolicy;
    private final com.kawa.ai.input.VisionInputService vision;

    /** 流式请求专用线程池，避免长时间占用 Tomcat 工作线程 */
    private final ExecutorService streamExecutor;

    public ChatController(AiAgent agent, ConversationMemory memory, ToolRegistry toolRegistry,
                          RagService ragService, EmbeddingModel embeddingModel, AiProperties props,
                          McpSessions mcpSessions, ObjectMapper mapper,
                          com.kawa.ai.governance.ToolPolicy toolPolicy, com.kawa.ai.tenant.TenantPolicy tenantPolicy) {
        this(agent, memory, toolRegistry, ragService, embeddingModel, props, mcpSessions, mapper,
                toolPolicy, tenantPolicy, new com.kawa.ai.input.VisionInputService(
                        props == null ? new AiProperties() : props, mapper == null ? new ObjectMapper() : mapper));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ChatController(AiAgent agent, ConversationMemory memory, ToolRegistry toolRegistry,
                          RagService ragService, EmbeddingModel embeddingModel, AiProperties props,
                          McpSessions mcpSessions, ObjectMapper mapper,
                          com.kawa.ai.governance.ToolPolicy toolPolicy, com.kawa.ai.tenant.TenantPolicy tenantPolicy,
                          com.kawa.ai.input.VisionInputService vision) {
        this.tenantPolicy = tenantPolicy;
        this.agent = agent;
        this.memory = memory;
        this.toolRegistry = toolRegistry;
        this.ragService = ragService;
        this.embeddingModel = embeddingModel;
        this.props = props;
        this.mcpSessions = mcpSessions;
        this.mapper = mapper;
        this.toolPolicy = toolPolicy;
        this.vision = vision;
        AtomicInteger seq = new AtomicInteger();
        this.streamExecutor = Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "ai-stream-" + seq.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
    }

    @PreDestroy
    public void shutdown() {
        streamExecutor.shutdownNow();
    }

    /**
     * 和智能体对话（一次性返回）
     *
     * <pre>
     * curl -X POST http://127.0.0.1:8060/ai/chat \
     *      -H "Content-Type: application/json" \
     *      -d '{"sessionId":"u1","message":"广州长隆亲子游怎么安排"}'
     * </pre>
     */
    @PostMapping("/chat")
    public R<AgentAnswer> chat(@RequestBody(required = false) ChatRequest request) {
        if (request == null || ((request.getMessage() == null || request.getMessage().trim().isEmpty())
                && (request.getImageDataUrl() == null || request.getImageDataUrl().isEmpty()))) {
            return R.error(R.CODE_ERROR_PARAM, "message 不能为空");
        }
        try {
            String question = vision.questionWithImage(request.getMessage(), request.getImageDataUrl());
            return R.ok(agent.chat(request.getSessionId(), question, Boolean.TRUE.equals(request.getWebSearch()), request.getRole()));
        } catch (org.springframework.web.server.ResponseStatusException exception) {
            return R.error(exception.getStatusCode().value(), exception.getReason());
        }
    }

    /**
     * 和智能体对话（流式，SSE）
     *
     * <p>事件类型：
     * <ul>
     *     <li>meta  —— 本次用的模型</li>
     *     <li>delta —— 增量文本</li>
     *     <li>reset —— 丢弃已收到的文本（这一轮其实是工具调用）</li>
     *     <li>tool  —— 一次工具调用结束</li>
     *     <li>done  —— 结束，带完整答案、引用和工具轨迹</li>
     *     <li>error —— 出错</li>
     * </ul>
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@RequestBody(required = false) ChatRequest request) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT);
        if (request == null || ((request.getMessage() == null || request.getMessage().isBlank()) && (request.getImageDataUrl() == null || request.getImageDataUrl().isBlank()))) {
            try {
                emitter.send(SseEmitter.event().name("error").data("{\"message\":\"message 不能为空\"}"));
            } catch (Exception ignored) {
                // 客户端可能已经断开
            }
                emitter.complete();
                com.kawa.ai.auth.AuthContext.clear();
                com.kawa.ai.tenant.TenantContext.clear();
            return emitter;
        }

        emitter.onTimeout(emitter::complete);
        emitter.onError(e -> log.debug("SSE 连接异常: {}", e.getMessage()));

        String question = request.getMessage();
        String sessionId = request.getSessionId();
        boolean webSearch = Boolean.TRUE.equals(request.getWebSearch());
        String role = request.getRole();
        String imageDataUrl = request.getImageDataUrl();
        if (imageDataUrl != null && !imageDataUrl.isBlank()) {
            try {
                vision.validate(imageDataUrl);
                if (!vision.available()) throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                        "尚未配置视觉模型，请设置 AI_VISION_BASE_URL、AI_VISION_MODEL 和 AI_VISION_API_KEY");
            } catch (org.springframework.web.server.ResponseStatusException exception) {
                send(emitter, "error", Map.of("message", exception.getReason()));
                emitter.complete();
                return emitter;
            }
        }
        // ThreadLocal（登录态/租户）不会自动带到线程池，这里快照后手动恢复
        final com.kawa.ai.auth.AuthUser authSnapshot = com.kawa.ai.auth.AuthContext.get();
        final String tenantSnapshot = com.kawa.ai.tenant.TenantContext.get();
        streamExecutor.submit(() -> {
            if (authSnapshot != null) {
                com.kawa.ai.auth.AuthContext.set(authSnapshot);
            }
            com.kawa.ai.tenant.TenantContext.set(tenantSnapshot);
            try {
                if (imageDataUrl != null && !imageDataUrl.isBlank()) {
                    send(emitter, "status", Map.of("message", "正在分析图片并提取搜索关键词…"));
                }
                String enrichedQuestion = vision.questionWithImage(question, imageDataUrl);
                agent.chatStream(sessionId, enrichedQuestion, webSearch, role, new AgentStreamListener() {
                    @Override
                    public void onMeta(String sid, String model, boolean fallback) {
                        Map<String, Object> meta = new LinkedHashMap<>();
                        meta.put("sessionId", sid);
                        meta.put("model", model);
                        meta.put("fallback", fallback);
                        send(emitter, "meta", meta);
                    }

                    @Override
                    public void onDelta(String text) {
                        if (text == null || text.isEmpty()) {
                            return;
                        }
                        Map<String, Object> data = new LinkedHashMap<>();
                        data.put("text", text);
                        send(emitter, "delta", data);
                    }

                    @Override
                    public void onReset() {
                        send(emitter, "reset", new LinkedHashMap<>());
                    }

                    @Override
                    public void onTool(ToolInvocation invocation) {
                        send(emitter, "tool", invocation);
                    }

                    @Override
                    public void onDone(AgentAnswer answer) {
                        send(emitter, "done", answer);
                        emitter.complete();
                    }

                    @Override
                    public void onError(String message) {
                        Map<String, Object> err = new LinkedHashMap<>();
                        err.put("message", message);
                        send(emitter, "error", err);
                        emitter.complete();
                    }
                });
            } catch (Exception e) {
                log.warn("流式问答异常: {}", e.getMessage());
                Map<String, Object> err = new LinkedHashMap<>();
                err.put("message", e instanceof org.springframework.web.server.ResponseStatusException statusException ? statusException.getReason() : "问答处理失败，请稍后重试");
                send(emitter, "error", err);
                emitter.complete();
            } finally {
                com.kawa.ai.auth.AuthContext.clear();
                com.kawa.ai.tenant.TenantContext.clear();
            }
        });
        return emitter;
    }

    private void send(SseEmitter emitter, String event, Object payload) {
        try {
            String json = payload instanceof String ? (String) payload : mapper.writeValueAsString(payload);
            emitter.send(SseEmitter.event().name(event).data(json));
        } catch (Exception e) {
            // 客户端断开很常见，忽略即可
            log.debug("SSE 发送失败({}): {}", event, e.getMessage());
        }
    }

    /** 清空某个会话的记忆 */
    @PostMapping("/session/clear")
    public R<Boolean> clearSession(@RequestParam String sessionId) {
        memory.clear(sessionId);
        return R.ok(true);
    }

    /** 服务自检 */
    /** 某个会话的历史消息（前端刷新/切换会话时用） */
    @GetMapping("/session/messages")
    public R<java.util.List<java.util.Map<String, String>>> messages(
            @RequestParam(required = false) String sessionId) {
        java.util.List<java.util.Map<String, String>> out = new java.util.ArrayList<>();
        for (com.kawa.ai.llm.LlmMessage m : memory.get(sessionId)) {
            java.util.Map<String, String> row = new java.util.LinkedHashMap<>();
            row.put("role", m.getRole());
            row.put("content", m.getContent());
            out.add(row);
        }
        return R.ok(out);
    }

    /** 会话列表（持久化后可见） */
    @GetMapping("/sessions")
    public R<java.util.List<java.util.Map<String, Object>>> sessions(
            @RequestParam(defaultValue = "20") int limit) {
        return R.ok(memory.listSessions(limit));
    }

    /** 当前领域 + 可选领域 */
    @GetMapping("/domain")
    public R<java.util.Map<String, Object>> domain() {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("current", DomainRuntime.get());
        m.put("available", java.util.Arrays.asList("ota", "trip", "doc", "travel"));
        m.put("tools", toolRegistry.all().size());
        return R.ok(m);
    }

    /** 保留旧入口以便客户端收到明确的迁移提示。 */
    @PostMapping("/domain")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.CONFLICT)
    public R<Void> switchDomain() {
        return R.error(409, "领域是实例启动配置，请设置 trip.ai.domain 后重启");
    }

    @GetMapping("/health")
    public R<Map<String, Object>> health() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("status", "UP");
        map.put("app", "trip-ai-agent-8060");
        map.put("domain", DomainRuntime.get());
        map.put("llmEnabled", props.getLlm().isEnabled());
        map.put("llmConfigured", props.getLlm().getApiKey() != null && !props.getLlm().getApiKey().isEmpty());
        map.put("llmModel", props.getLlm().getModel());
        map.put("embeddingModel", embeddingModel.name());
        map.put("embeddingDim", embeddingModel.dim());
        map.put("tools", toolRegistry.all().size());
        map.put("chatSessions", memory.sessionCount());
        map.put("mcpSessions", mcpSessions.size());
        map.put("streaming", true);
        Map<String, Object> rag = new LinkedHashMap<>();
        rag.put("chunksInMemory", ragService.stats().get("chunkInMemory"));
        rag.put("topK", props.getRag().getTopK());
        map.put("rag", rag);
        return R.ok(map);
    }

    /** 列出 Agent / MCP 共用的工具清单，方便调试 */
    @GetMapping("/tools")
    public R<List<Map<String, Object>>> tools() {
        List<Map<String, Object>> list = new ArrayList<>();
        String showRole = tenantPolicy.chatRole(props.getDemo().isEnabled());
        for (AgentTool tool : toolRegistry.all()) {
            if (!toolPolicy.allowed(tool, showRole)) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", tool.name());
            m.put("description", tool.description());
            m.put("inputSchema", tool.inputSchema());
            list.add(m);
        }
        return R.ok(list);
    }

    /** 给前端调试用：模型看到的工具签名 */
    @GetMapping("/tool-specs")
    public R<List<LlmToolSpec>> toolSpecs() {
        return R.ok(toolRegistry.specs());
    }

    /** 测试用：等待线程池结束（不在生产路径上） */
    void awaitStreams() throws InterruptedException {
        streamExecutor.awaitTermination(1, TimeUnit.SECONDS);
    }
}
