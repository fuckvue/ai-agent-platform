package com.kawa.ai.llm;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 模型决定要调用的一次工具
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmToolCall {
    private String id;
    private String name;
    /** 模型给的参数，是 JSON 字符串 */
    private String arguments;

    public JsonNode parseArguments(com.fasterxml.jackson.databind.ObjectMapper mapper) {
        try {
            if (arguments == null || arguments.trim().isEmpty()) {
                return mapper.createObjectNode();
            }
            return mapper.readTree(arguments);
        } catch (Exception e) {
            return mapper.createObjectNode();
        }
    }
}
