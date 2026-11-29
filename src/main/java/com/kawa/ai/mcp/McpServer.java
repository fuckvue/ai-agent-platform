package com.kawa.ai.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.Json;
import com.kawa.ai.tool.ToolOutcome;
import com.kawa.ai.kb.KnowledgeBaseService;
import com.kawa.ai.tool.ToolRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

/**
 * MCP Server 的协议实现（JSON-RPC 2.0）。
 *
 * <p>实现了 MCP 里最常用的几组能力：
 * <ul>
 *     <li>initialize / ping —— 握手与心跳</li>
 *     <li>tools/list、tools/call —— 把旅行工具暴露给任意 MCP 客户端</li>
 *     <li>resources/list、resources/read —— 把攻略/游记当成资源读取</li>
 *     <li>prompts/list、prompts/get —— 内置「行程规划」提示词模板</li>
 * </ul>
 * 传输层由 Controller 负责（Streamable HTTP 与老版 SSE 共用这一份逻辑）。
 */
@Slf4j
@Service
public class McpServer {

    /** 支持的协议版本，从新到旧 */
    private static final String[] SUPPORTED = {"2025-06-18", "2025-03-26", "2024-11-05", "2024-10-07"};

    private final ObjectMapper mapper;
    private final ToolRegistry tools;
    private final KnowledgeBaseService kb;
    private final AiProperties props;

    public McpServer(ObjectMapper mapper, ToolRegistry tools, KnowledgeBaseService kb, AiProperties props) {
        this.mapper = mapper;
        this.tools = tools;
        this.kb = kb;
        this.props = props;
    }

    /**
     * 处理一条 JSON-RPC 消息
     *
     * @return 响应体；如果是 notification（没有 id），返回 null
     */
    public ObjectNode handle(JsonNode request) {
        if (request == null || !request.isObject()) {
            return error(null, -32600, "Invalid Request");
        }
        JsonNode id = request.get("id");
        String method = request.path("method").asText("");
        JsonNode params = request.path("params");

        if (method.isEmpty()) {
            return error(id, -32600, "缺少 method");
        }
        try {
            switch (method) {
                case "initialize":
                    return ok(id, initialize(params));
                case "ping":
                    return ok(id, mapper.createObjectNode());
                case "tools/list":
                    return ok(id, toolsList());
                case "tools/call":
                    return ok(id, toolsCall(params));
                case "resources/list":
                    return ok(id, resourcesList());
                case "resources/read":
                    return ok(id, resourcesRead(params));
                case "prompts/list":
                    return ok(id, promptsList());
                case "prompts/get":
                    return ok(id, promptsGet(params));
                case "logging/setLevel":
                    return ok(id, mapper.createObjectNode());
                default:
                    if (method.startsWith("notifications/")) {
                        return null;
                    }
                    return error(id, -32601, "Method not found: " + method);
            }
        } catch (RpcError e) {
            return error(id, e.code, e.getMessage());
        } catch (Exception e) {
            log.warn("MCP 处理异常 {}: {}", method, e.getMessage());
            return error(id, -32603, "Internal error: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ 各方法

    private ObjectNode initialize(JsonNode params) {
        String requested = params.path("protocolVersion").asText("2024-11-05");
        String version = isSupported(requested) ? requested : props.getMcp().getDefaultProtocolVersion();

        ObjectNode result = mapper.createObjectNode();
        result.put("protocolVersion", version);

        ObjectNode capabilities = result.putObject("capabilities");
        ObjectNode toolsCap = capabilities.putObject("tools");
        toolsCap.put("listChanged", false);
        ObjectNode resourcesCap = capabilities.putObject("resources");
        resourcesCap.put("subscribe", false);
        resourcesCap.put("listChanged", false);
        ObjectNode promptsCap = capabilities.putObject("prompts");
        promptsCap.put("listChanged", false);
        capabilities.putObject("logging");

        ObjectNode serverInfo = result.putObject("serverInfo");
        serverInfo.put("name", props.getMcp().getServerName());
        serverInfo.put("version", props.getMcp().getServerVersion());

        result.put("instructions",
                "马蜂窝旅行平台的 MCP 服务：可以用 search_knowledge 做攻略知识库检索，"
                        + "list_strategies / get_strategy / list_travels / get_travel / list_destinations "
                        + "查询真实数据，strategy_rankings 查榜单，data_stats 查数据规模。");
        return result;
    }

    // MCP 不提供聊天审批上下文，仅开放逐项审查过的只读查询。
    private static final java.util.Set<String> MCP_READ_TOOLS = new java.util.HashSet<>(Arrays.asList(
            "query_fault_code", "search_ota_knowledge", "query_network_status", "ota_overview",
            "query_ota_task", "get_vehicle_info", "list_documents", "read_document", "search_knowledge_base"));

    private boolean exposed(AgentTool tool) {
        return MCP_READ_TOOLS.contains(tool.name()) && !tool.writeOperation() && "viewer".equals(tool.requiredRole());
    }

    private ObjectNode toolsList() {
        ObjectNode result = mapper.createObjectNode();
        ArrayNode arr = result.putArray("tools");
        for (AgentTool tool : tools.all()) {
            if (!exposed(tool)) continue;
            ObjectNode t = arr.addObject();
            t.put("name", tool.name());
            t.put("description", tool.description());
            t.set("inputSchema", tool.inputSchema());
        }
        return result;
    }

    private ObjectNode toolsCall(JsonNode params) {
        String name = params.path("name").asText("");
        JsonNode args = params.has("arguments") ? params.get("arguments") : mapper.createObjectNode();
        if (!tools.find(name).filter(this::exposed).isPresent()) {
            throw new RpcError(-32602, "工具不可用");
        }
        ToolOutcome outcome = tools.invoke(name, args);

        ObjectNode result = mapper.createObjectNode();
        ArrayNode content = result.putArray("content");
        ObjectNode text = content.addObject();
        text.put("type", "text");
        text.put("text", outcome.getText());
        result.put("isError", outcome.isError());
        if (outcome.getPayload() != null) {
            result.set("structuredContent", outcome.getPayload());
        }
        return result;
    }

    /** 资源 = 知识库里已导入的文档，便于 MCP 客户端按 uri 读取原文 */
    private ObjectNode resourcesList() {
        ObjectNode result = mapper.createObjectNode();
        ArrayNode arr = result.putArray("resources");
        for (Map<String, Object> row : kb.list()) {
            long id = Json.asLong(row.get("id"), 0);
            ObjectNode r = arr.addObject();
            r.put("uri", "kb://doc/" + id);
            r.put("name", String.valueOf(row.get("name")));
            r.put("description", "已导入文档，共 " + row.get("charCount") + " 字");
            r.put("mimeType", "text/plain");
        }
        return result;
    }

    private ObjectNode resourcesRead(JsonNode params) {
        String uri = params.path("uri").asText("");
        if (!uri.startsWith("kb://doc/")) {
            throw new RpcError(-32602, "只支持 kb://doc/{id} 形式的资源: " + uri);
        }
        long id;
        try {
            id = Long.parseLong(uri.substring("kb://doc/".length()));
        } catch (NumberFormatException e) {
            throw new RpcError(-32602, "id 不是数字: " + uri);
        }
        Map<String, Object> row = kb.read(id);
        if (row == null || row.isEmpty()) {
            throw new RpcError(-32602, "资源不存在: " + uri);
        }

        ObjectNode result = mapper.createObjectNode();
        ArrayNode contents = result.putArray("contents");
        ObjectNode c = contents.addObject();
        c.put("uri", uri);
        c.put("mimeType", "text/plain");
        c.put("text", String.valueOf(row.get("content")));
        return result;
    }
    private ObjectNode promptsList() {
        ObjectNode result = mapper.createObjectNode();
        ArrayNode arr = result.putArray("prompts");
        ObjectNode p = arr.addObject();
        p.put("name", "plan_trip");
        p.put("description", "根据目的地和天数，让智能体结合平台攻略/游记做一份行程规划");
        ArrayNode args = p.putArray("arguments");
        ObjectNode a1 = args.addObject();
        a1.put("name", "dest");
        a1.put("description", "目的地，例如 广州");
        a1.put("required", true);
        ObjectNode a2 = args.addObject();
        a2.put("name", "days");
        a2.put("description", "游玩天数，例如 3");
        a2.put("required", false);
        return result;
    }

    private ObjectNode promptsGet(JsonNode params) {
        String name = params.path("name").asText("");
        if (!"plan_trip".equals(name)) {
            throw new RpcError(-32602, "未知 prompt: " + name);
        }
        JsonNode args = params.path("arguments");
        String dest = args.path("dest").asText("目的地");
        String days = args.path("days").asText("3");

        String text = "我要去" + dest + "玩 " + days + " 天，请先检索平台上的攻略和游记，"
                + "再给我一份按天安排的行程，包含每一天的看点、吃住建议，并在最后列出引用到的攻略标题。";

        ObjectNode result = mapper.createObjectNode();
        result.put("description", dest + " " + days + " 天行程规划");
        ArrayNode messages = result.putArray("messages");
        ObjectNode m = messages.addObject();
        m.put("role", "user");
        ObjectNode content = m.putObject("content");
        content.put("type", "text");
        content.put("text", text);
        return result;
    }

    private boolean isSupported(String version) {
        return Arrays.asList(SUPPORTED).contains(version);
    }

    // ------------------------------------------------------------------ JSON-RPC 包装

    private ObjectNode ok(JsonNode id, JsonNode result) {
        ObjectNode resp = mapper.createObjectNode();
        resp.put("jsonrpc", "2.0");
        if (id == null || id.isNull()) {
            resp.putNull("id");
        } else {
            resp.set("id", id);
        }
        resp.set("result", result == null ? mapper.createObjectNode() : result);
        return resp;
    }

    private ObjectNode error(JsonNode id, int code, String message) {
        ObjectNode resp = mapper.createObjectNode();
        resp.put("jsonrpc", "2.0");
        if (id == null) {
            resp.putNull("id");
        } else {
            resp.set("id", id);
        }
        ObjectNode err = resp.putObject("error");
        err.put("code", code);
        err.put("message", message == null ? "error" : message);
        return resp;
    }

    /** 业务校验失败 */
    public static class RpcError extends RuntimeException {
        private final int code;

        public RpcError(int code, String message) {
            super(message);
            this.code = code;
        }
    }

    /** 给 Controller 判断是否需要新开会话 */
    public static boolean isInitialize(JsonNode request) {
        return request != null && "initialize".equals(request.path("method").asText(""));
    }

    public Optional<AgentTool> findTool(String name) {
        return tools.find(name);
    }
}
