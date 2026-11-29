package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一次工具执行的结果。
 *
 * <p>text 是喂给大模型的字符串（就是 payload 的 JSON 序列化），
 * payload 同时返回给前端和 MCP 客户端。
 */
@Slf4j
@Getter
public class ToolOutcome {

    private final String text;
    private final JsonNode payload;
    private final List<Citation> citations;
    private final boolean error;

    private ToolOutcome(String text, JsonNode payload, List<Citation> citations, boolean error) {
        this.text = text;
        this.payload = payload;
        this.citations = citations == null ? Collections.emptyList() : citations;
        this.error = error;
    }

    public static ToolOutcome of(JsonNode payload, List<Citation> citations) {
        return new ToolOutcome(payload == null ? "{}" : payload.toString(), payload, citations, false);
    }

    public static ToolOutcome of(JsonNode payload) {
        return of(payload, Collections.emptyList());
    }

    public static ToolOutcome error(String message) {
        try {
            ObjectMapper mapper = new ObjectMapper();
            return new ToolOutcome("{\"error\":" + mapper.writeValueAsString(message) + "}",
                    mapper.createObjectNode().put("error", message),
                    new ArrayList<>(), true);
        } catch (Exception e) {
            return new ToolOutcome("{\"error\":\"tool failed\"}", null, Collections.emptyList(), true);
        }
    }
}
