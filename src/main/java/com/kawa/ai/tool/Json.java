package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Date;
import java.util.Map;

/**
 * 工具层共用的小工具
 */
public final class Json {

    public static final ObjectMapper MAPPER = new ObjectMapper();

    private Json() {
    }

    /**
     * 从 JDBC 返回的 Map 里挑几个字段转成 JSON 节点（自动跳过 null，日期转字符串）
     */
    public static ObjectNode sub(Map<String, Object> row, String... keys) {
        ObjectNode node = MAPPER.createObjectNode();
        if (row == null) {
            return node;
        }
        for (String k : keys) {
            Object v = row.get(k);
            if (v == null) {
                continue;
            }
            if (v instanceof Date) {
                node.put(k, v.toString());
            } else if (v instanceof Number) {
                node.put(k, ((Number) v).doubleValue());
            } else if (v instanceof Boolean) {
                node.put(k, (Boolean) v);
            } else {
                node.put(k, String.valueOf(v));
            }
        }
        return node;
    }

    public static long asLong(Object v, long def) {
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        try {
            return v == null ? def : Long.parseLong(String.valueOf(v));
        } catch (Exception e) {
            return def;
        }
    }
}
