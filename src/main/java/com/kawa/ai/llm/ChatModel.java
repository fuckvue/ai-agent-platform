package com.kawa.ai.llm;

import java.util.List;

/**
 * 对话模型抽象：屏蔽「远程大模型」和「本地规则引擎」的差异，
 * Agent 循环只依赖这个接口，所以就算没有 key 也能完整跑通。
 */
public interface ChatModel {

    String name();

    /** 当前是否可用（例如 key 没配就返回 false） */
    boolean available();

    /**
     * 让模型看一遍对话历史 + 可用工具，返回「直接回答」或「要调哪些工具」
     */
    LlmCompletion complete(List<LlmMessage> messages, List<LlmToolSpec> tools);

    /**
     * 流式版本：一边生成一边把增量文本回调出去。
     *
     * <p>默认实现退化成「一次性生成 + 一次性回调」，
     * 真正支持流式的实现（OpenAI 兼容）会覆盖它。
     */
    default LlmCompletion stream(List<LlmMessage> messages, List<LlmToolSpec> tools, StreamCallback callback) {
        LlmCompletion completion = complete(messages, tools);
        if (callback != null && completion.getContent() != null && !completion.getContent().isEmpty()) {
            callback.onDelta(completion.getContent());
        }
        return completion;
    }
}
