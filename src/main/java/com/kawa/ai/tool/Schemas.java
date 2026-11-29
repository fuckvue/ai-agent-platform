package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * 拼 JSON Schema 的小工具，省得每个工具都手写一堆 node 操作。
 */
public final class Schemas {

    private Schemas() {
    }

    public static ObjectNode schema() {
        ObjectNode s = Json.MAPPER.createObjectNode();
        s.put("type", "object");
        s.putObject("properties");
        s.put("additionalProperties", false);
        return s;
    }

    public static ObjectNode str(ObjectNode schema, String name, String desc) {
        props(schema).putObject(name).put("type", "string").put("description", desc);
        return schema;
    }

    public static ObjectNode integer(ObjectNode schema, String name, String desc) {
        props(schema).putObject(name).put("type", "integer").put("description", desc);
        return schema;
    }

    public static ObjectNode required(ObjectNode schema, String... names) {
        ArrayNode arr = Json.MAPPER.createArrayNode();
        for (String n : names) {
            arr.add(n);
        }
        schema.set("required", arr);
        return schema;
    }

    private static ObjectNode props(ObjectNode schema) {
        return (ObjectNode) schema.get("properties");
    }
}
