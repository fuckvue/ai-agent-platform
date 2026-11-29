package com.kawa.ai.trip;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.auth.AuthContext;
import com.kawa.ai.auth.AuthUser;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.Json;
import com.kawa.ai.tool.Schemas;
import com.kawa.ai.tool.ToolOutcome;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 我的游记：任何登录用户都能看自己的游记、删自己写的游记。
 *
 * <p>关键在归属校验：先查详情拿 authorId，和当前登录用户比对，
 * 不是自己的直接拒绝——不能靠"前端说是我的"。
 */
@Component
public class TripMyTravelTool implements AgentTool {

    private final TripApiClient client;

    public TripMyTravelTool(TripApiClient client) {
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
        // 自己的内容自己删：工具内部已做归属校验，不属于高风险写操作，不走审批
        return false;
    }

    @Override
    public String requiredRole() {
        // 普通用户（viewer）也能操作自己的内容
        return "viewer";
    }

    @Override
    public String name() {
        return "trip_my_travel";
    }

    @Override
    public String description() {
        return "管理自己写的游记：action=delete 删除（id，只能删自己的），action=check 查看某篇是否属于自己的。"
                + "用户说「把我那篇游记删掉」时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode s = Schemas.schema();
        Schemas.str(s, "action", "list（我的游记）/ delete（删除自己的游记）/ check（确认归属）");
        Schemas.integer(s, "id", "游记 id（list 时可空）");
        return Schemas.required(s, "action");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        AuthUser me = AuthContext.get();
        if (me == null || me.getUserId() == null) {
            return ToolOutcome.error("未登录");
        }
        long id = args.path("id").asLong(0);
        String action = args.path("action").asText("delete").trim().toLowerCase();

        // 列出我写的游记
        if ("list".equals(action)) {
            java.util.List<java.util.Map<String, Object>> mine = new java.util.ArrayList<>();
            for (java.util.Map<String, Object> t : client.listTravels(50)) {
                Object idObj = t.get("id");
                if (idObj == null) {
                    continue;
                }
                JsonNode d = client.travelDetail(((Number) idObj).longValue());
                if (owns(d, me)) {
                    Map<String, Object> m = new LinkedHashMap<>(t);
                    m.put("mine", true);
                    mine.add(m);
                }
            }
            ObjectNode root2 = Json.MAPPER.createObjectNode();
            root2.put("tool", name());
            ArrayNode arr = root2.putArray("travels");
            for (java.util.Map<String, Object> t : mine) {
                ObjectNode n = arr.addObject();
                t.forEach((k, v2) -> n.putPOJO(k, v2));
            }
            root2.put("text", "你（" + me.getNickname() + "）共写了 " + mine.size() + " 篇游记。");
            return ToolOutcome.of(root2);
        }

        JsonNode detail = client.travelDetail(id);
        if (detail == null || detail.path("id").asLong(0) == 0) {
            return ToolOutcome.error("游记不存在：" + id);
        }
        long authorId = detail.path("authorId").asLong(0);
        String title = detail.path("title").asText("");

        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("travelId", id);
        root.put("title", title);

        if (authorId != me.getUserId()) {
            root.put("text", "游记 " + id + "《" + title + "》不是你写的（作者 id=" + authorId
                    + "），只能删除自己的游记。");
            return ToolOutcome.error("只能删除自己写的游记");
        }

        if ("check".equals(action)) {
            root.put("text", "游记 " + id + "《" + title + "》属于你，可以删除。");
            return ToolOutcome.of(root);
        }

        String r = client.deleteTravel(id);
        root.put("result", r);
        root.put("text", "成功".equals(r)
                ? "已删除你的游记 " + id + "《" + title + "》。"
                : "删除失败：" + r);
        if (!"成功".equals(r)) {
            return ToolOutcome.error("删除失败: " + r);
        }
        return ToolOutcome.of(root);
    }

    /** 供其它工具复用：判断某篇是否属于当前用户 */
    public static boolean owns(JsonNode detail, AuthUser me) {
        return detail != null && me != null && me.getUserId() != null
                && detail.path("authorId").asLong(0) == me.getUserId();
    }

    static Map<String, Object> row(String title, long id) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("title", title);
        return m;
    }
}
