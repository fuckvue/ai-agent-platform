package com.kawa.ai.llm;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 暴露给模型的工具描述（name + description + JSON Schema）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LlmToolSpec {
    private String name;
    private String description;
    private JsonNode inputSchema;
}
