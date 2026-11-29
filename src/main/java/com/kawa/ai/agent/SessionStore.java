package com.kawa.ai.agent;

import com.kawa.ai.llm.LlmMessage;

import java.util.List;
import java.util.Map;

/**
 * 会话存储抽象（按租户隔离）：Redis（生产/多实例）或 JDBC（单机兜底）。
 */
public interface SessionStore {

    /** 存储类型，日志和 /ai/sessions 里展示 */
    String name();

    List<LlmMessage> get(String tenant, String sessionId, int limit);

    void append(String tenant, String sessionId, String role, String content);

    void clear(String tenant, String sessionId);

    int count(String tenant);

    List<Map<String, Object>> list(String tenant, int limit);

    /** 只保留最近 max 条（Redis 实现会裁剪 LIST） */
    default void trim(String tenant, String sessionId, int max) {
        // 默认不处理：JDBC 按查询上限返回即可
    }

    /** 清理 N 天前的数据；Redis 靠 key TTL，返回 0 */
    int purge(int days);
}
