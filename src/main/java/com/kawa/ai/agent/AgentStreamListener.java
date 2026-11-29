package com.kawa.ai.agent;

/**
 * Agent 流式事件回调，Controller 把它翻译成 SSE 事件推给浏览器。
 */
public interface AgentStreamListener {

    /** 开始前先告诉客户端用的是哪个模型 */
    default void onMeta(String sessionId, String model, boolean fallback) {
    }

    /** 模型吐出一段文本 */
    default void onDelta(String text) {
    }

    /** 丢弃前端已经收到的文本（本轮其实是工具调用，不是答案） */
    default void onReset() {
    }

    /** 一次工具调用结束 */
    default void onTool(ToolInvocation invocation) {
    }

    /** 全部结束 */
    default void onDone(AgentAnswer answer) {
    }

    /** 出错 */
    default void onError(String message) {
    }
}
