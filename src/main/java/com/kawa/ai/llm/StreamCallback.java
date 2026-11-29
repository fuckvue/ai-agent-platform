package com.kawa.ai.llm;

/**
 * 流式增量回调：模型每吐一段文字就回调一次
 */
@FunctionalInterface
public interface StreamCallback {

    /** 收到一段增量文本 */
    void onDelta(String text);

    /** 什么都不做（给不关心流式的调用方用） */
    StreamCallback NOOP = text -> {
    };
}
