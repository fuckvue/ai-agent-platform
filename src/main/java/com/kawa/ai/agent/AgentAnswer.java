package com.kawa.ai.agent;

import com.kawa.ai.tool.Citation;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Agent 的一次应答
 */
@Data
@Builder
public class AgentAnswer {
    private String sessionId;
    private String answer;
    /** 实际使用的模型：openai-compatible:xxx 或 rule-based-fallback */
    private String model;
    /** 是否降级到规则引擎 */
    private boolean fallback;
    private long costMs;
    private List<ToolInvocation> toolCalls;
    private List<Citation> citations;
}
