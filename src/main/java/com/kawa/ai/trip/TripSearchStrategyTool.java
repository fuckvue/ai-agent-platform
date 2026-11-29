package com.kawa.ai.trip;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.Json;
import com.kawa.ai.tool.Schemas;
import com.kawa.ai.tool.ToolOutcome;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 查攻略：按关键词搜索，或按 id 看详情。
 */
@Component
public class TripSearchStrategyTool implements AgentTool {

    private final TripApiClient client;

    public TripSearchStrategyTool(TripApiClient client) {
        this.client = client;
    }

    @Override
    public String domain() {
        return "trip";
    }

    @Override
    public boolean requiresLogin() {
        return true;
    }

    @Override
    public String name() {
        return "trip_search_strategy";
    }

    @Override
    public String description() {
        return "查询旅游攻略。给 keyword 做关键词搜索（标题/摘要/目的地），给 id 看某篇攻略详情；"
                + "都不给则返回热门攻略。用户问「有什么攻略」「广州怎么玩」时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode s = Schemas.schema();
        Schemas.str(s, "keyword", "关键词，如 广州 / 亲子 / 美食，可空");
        Schemas.integer(s, "id", "攻略 id，给了就查详情，可空");
        Schemas.integer(s, "limit", "返回条数，默认 5");
        return s;
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());

        long id = args.path("id").asLong(0);
        if (id > 0) {
            JsonNode d = client.strategyDetail(id);
            if (d == null) {
                return ToolOutcome.error("攻略不存在或 trip 服务不可用");
            }
            root.set("strategy", d);
            root.put("text", "攻略《" + d.path("title").asText("") + "》详情已返回。");
            return ToolOutcome.of(root);
        }

        String keyword = args.path("keyword").asText("");
        int limit = args.path("limit").asInt(5);
        List<Map<String, Object>> list = client.searchStrategies(keyword, Math.max(1, Math.min(limit, 20)));
        ArrayNode arr = root.putArray("strategies");
        for (Map<String, Object> m : list) {
            ObjectNode n = arr.addObject();
            m.forEach((k, v) -> n.putPOJO(k, v));
        }
        root.put("keyword", keyword);
        root.put("text", list.isEmpty()
                ? "没有找到" + (keyword.isEmpty() ? "" : "关键词「" + keyword + "」相关") + "的攻略。"
                : "找到 " + list.size() + " 篇攻略。");
        return ToolOutcome.of(root);
    }
}
