package com.kawa.ai.llm;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 一条对话消息（对齐 OpenAI Chat Completions 的 message 结构）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmMessage {

    /** system / user / assistant / tool */
    private String role;
    private String content;
    /** 可选 data URL 图片，不持久化到会话历史。 */
    private String imageUrl;
    /** role=tool 时回填，对应 tool_calls 里的 id */
    private String toolCallId;
    /** role=tool 时可带工具名 */
    private String name;
    /** role=assistant 且要发起工具调用时使用 */
    private List<LlmToolCall> toolCalls;

    public static LlmMessage system(String content) {
        return LlmMessage.builder().role("system").content(content).build();
    }

    public static LlmMessage user(String content) {
        return LlmMessage.builder().role("user").content(content).build();
    }

    public static LlmMessage assistant(String content) {
        return LlmMessage.builder().role("assistant").content(content).build();
    }

    public static LlmMessage tool(String toolCallId, String name, String content) {
        return LlmMessage.builder().role("tool").toolCallId(toolCallId).name(name).content(content).build();
    }
}
