package com.kawa.ai.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.kawa.ai.mcp.McpServer;
import com.kawa.ai.tenant.TenantContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MCP 的老版 HTTP+SSE 传输（2024-11-05），为了兼容还没升级的客户端。
 *
 * <p>流程：GET /sse 建立长连接 -> 服务端先推一个 {@code endpoint} 事件告诉客户端往哪 POST
 * -> 客户端 POST /message?sessionId=xxx -> 结果通过 SSE 的 {@code message} 事件推回去。
 */
@Slf4j
@RestController
public class McpSseController {

    private final McpServer server;
    @lombok.Value
    private static class Stream {
        String owner;
        SseEmitter emitter;
    }

    private final Map<String, Stream> emitters = new ConcurrentHashMap<>();

    public McpSseController(McpServer server) {
        this.server = server;
    }

    @GetMapping(value = "/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter sse() {
        String sessionId = UUID.randomUUID().toString();
        SseEmitter emitter = new SseEmitter(0L);
        emitters.put(sessionId, new Stream(TenantContext.requestIdentity(), emitter));
        emitter.onCompletion(() -> emitters.remove(sessionId));
        emitter.onTimeout(() -> emitters.remove(sessionId));
        emitter.onError(e -> emitters.remove(sessionId));
        try {
            emitter.send(SseEmitter.event().name("endpoint").data("/message?sessionId=" + sessionId));
            log.info("MCP SSE 会话建立: {}, 当前连接数 {}", sessionId, emitters.size());
        } catch (IOException e) {
            emitters.remove(sessionId);
            emitter.completeWithError(e);
        }
        return emitter;
    }

    @PostMapping("/message")
    public ResponseEntity<Void> message(@RequestParam String sessionId, @RequestBody JsonNode body) {
        Stream stream = emitters.get(sessionId);
        if (stream == null || !TenantContext.requestIdentity().equals(stream.owner)) {
            log.warn("MCP SSE 会话不存在或已断开: {}", sessionId);
            return ResponseEntity.notFound().build();
        }
        SseEmitter emitter = stream.emitter;
        JsonNode result = server.handle(body);
        if (result != null) {
            try {
                emitter.send(SseEmitter.event().name("message").data(result.toString()));
            } catch (IOException e) {
                emitters.remove(sessionId);
                return ResponseEntity.status(410).build();
            }
        }
        return ResponseEntity.accepted().build();
    }
}
