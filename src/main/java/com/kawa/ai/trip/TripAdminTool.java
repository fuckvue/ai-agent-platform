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
 * 后台管理：游记列表与审核。
 */
@Component
public class TripAdminTool implements AgentTool {

    private final TripApiClient client;

    public TripAdminTool(TripApiClient client) {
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
    public boolean writeOperation() {
        return true;
    }

    @Override
    public String requiredRole() {
        // 审核/删除属于运营及以上（level >= 11）
        return "operator";
    }

    @Override
    public String name() {
        return "trip_admin";
    }

    @Override
    public String description() {
        return "后台管理：action=list 查看游记列表，action=audit 审核游记（id + state：2 通过 / 3 拒绝），action=delete 删除游记（id）。"
                + "用户说「看看后台有哪些游记」「把这篇游记审核通过」时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode s = Schemas.schema();
        Schemas.str(s, "action", "list（列表）/ audit（审核）/ delete（删除）");
        Schemas.integer(s, "id", "游记 id，审核时必填");
        Schemas.integer(s, "state", "审核结果：2 通过 / 3 拒绝");
        Schemas.integer(s, "limit", "列表条数，默认 10");
        return Schemas.required(s, "action");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String action = args.path("action").asText("list").trim().toLowerCase();
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());

        if ("delete".equals(action)) {
            long id = args.path("id").asLong(0);
            if (id <= 0) {
                return ToolOutcome.error("删除需要 id");
            }
            String r = client.deleteTravel(id);
            if (!"成功".equals(r)) return ToolOutcome.error(r);
            root.put("result", r);
            root.put("text", "成功".equals(r) ? "游记 " + id + " 已删除。" : "删除失败：" + r);
            return ToolOutcome.of(root);
        }

        if ("audit".equals(action)) {
            long id = args.path("id").asLong(0);
            int state = args.path("state").asInt(0);
            if (id <= 0 || (state != 2 && state != 3)) {
                return ToolOutcome.error("审核需要 id 和 state（2 通过 / 3 拒绝）");
            }
            String r = client.auditTravel(id, state);
            if (!"成功".equals(r)) return ToolOutcome.error(r);
            root.put("result", r);
            root.put("text", "成功".equals(r)
                    ? "游记 " + id + " 已" + (state == 2 ? "审核通过" : "拒绝") + "。"
                    : "审核失败：" + r);
            return ToolOutcome.of(root);
        }

        int limit = args.path("limit").asInt(10);
        List<Map<String, Object>> list = client.listTravels(Math.max(1, Math.min(limit, 50)));
        ArrayNode arr = root.putArray("travels");
        for (Map<String, Object> m : list) {
            ObjectNode n = arr.addObject();
            m.forEach((k, v) -> n.putPOJO(k, v));
        }
        root.put("text", "后台共返回 " + list.size() + " 篇游记。");
        return ToolOutcome.of(root);
    }
}
