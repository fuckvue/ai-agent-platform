package com.kawa.ai.agent;

import com.kawa.ai.tool.Citation;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一次工具调用的轨迹，返回给前端展示「Agent 想了什么、调了什么」
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ToolInvocation {
    private String name;
    /** 模型给出的原始参数 JSON */
    private String arguments;
    /** 工具返回（截断后） */
    private String result;
    private boolean error;
    private long costMs;
}
