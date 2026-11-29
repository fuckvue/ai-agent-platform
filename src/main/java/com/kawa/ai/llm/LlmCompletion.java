package com.kawa.ai.llm;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.List;

/**
 * 模型一次返回：要么给最终回答，要么给一组工具调用
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmCompletion {
    private String content;
    private List<LlmToolCall> toolCalls;
    private String finishReason;

    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }

    public static LlmCompletion ofText(String content) {
        return LlmCompletion.builder().content(content).toolCalls(Collections.emptyList()).finishReason("stop").build();
    }

    public static LlmCompletion ofTools(List<LlmToolCall> calls) {
        return LlmCompletion.builder().toolCalls(calls).finishReason("tool_calls").build();
    }
}
