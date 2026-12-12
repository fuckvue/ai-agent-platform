package com.kawa.ai.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.kawa.ai.mcp.McpServer;
import com.kawa.ai.mcp.McpSessions;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletResponse;

/**
 * MCP 的 Streamable HTTP 传输（2025-03-26 起的推荐方式）。
 *
 * <p>客户端只需要一个端点：{@code POST /mcp}，请求体是 JSON-RPC，响应也是 JSON。
 * 以 Claude Desktop / Cursor / 自研 Agent 为例，把 "type": "http" 的 MCP server 指到
 * {@code http://127.0.0.1:8060/mcp} 即可。
 */
@Slf4j
@RestController
public class McpController {

    private final McpServer server;
    private final McpSessions sessions;

    public McpController(McpServer server, McpSessions sessions) {
        this.server = server;
        this.sessions = sessions;
    }

    @PostMapping(value = "/mcp", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<JsonNode> post(@RequestBody JsonNode body,
                                        @RequestHeader(value = "Mcp-Session-Id", required = false) String sessionId,
                                        @RequestHeader(value = "MCP-Protocol-Version", required = false) String protocol,
                                        HttpServletResponse response) {
        boolean initialize = McpServer.isInitialize(body);
        String sid = sessionId;
        if (sid != null && !sessions.isValid(sid)) {
            return ResponseEntity.notFound().build();
        }
        if (initialize || sid == null) {
            sid = sessions.create();
        }
        response.setHeader("Mcp-Session-Id", sid);
        if (protocol != null && !protocol.isEmpty()) {
            response.setHeader("MCP-Protocol-Version", protocol);
        }

        JsonNode result = server.handle(body);
        if (result == null) {
            // notification：按规范返回 202 且没有 body
            return ResponseEntity.status(HttpStatus.ACCEPTED).build();
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body(result);
    }

    /** 本服务不提供服务端主动推送，按规范返回 405 让客户端退化为纯 POST */
    @GetMapping("/mcp")
    public ResponseEntity<Void> get() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .header(HttpHeaders.ALLOW, "POST, DELETE")
                .build();
    }

    /** 主动结束会话 */
    @DeleteMapping("/mcp")
    public ResponseEntity<Void> delete(@RequestHeader(value = "Mcp-Session-Id", required = false) String sessionId) {
        if (!sessions.isValid(sessionId)) return ResponseEntity.notFound().build();
        sessions.remove(sessionId);
        return ResponseEntity.ok().build();
    }
}
