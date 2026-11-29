package com.kawa.ai.trip;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.Json;
import com.kawa.ai.tool.Schemas;
import com.kawa.ai.tool.ToolOutcome;
import org.springframework.stereotype.Component;

/**
 * 写评论：攻略评论或游记评论。
 */
@Component
public class TripCommentTool implements AgentTool {

    private final TripApiClient client;

    public TripCommentTool(TripApiClient client) {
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
        return "operator";
    }

    @Override
    public String name() {
        return "trip_comment";
    }

    @Override
    public String description() {
        return "给攻略或游记发表评论（写操作）。需要 type（strategy/travel）、targetId、content。"
                + "用户说「给这篇攻略评论」「在游记下留言」时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode s = Schemas.schema();
        Schemas.str(s, "type", "评论对象：strategy（攻略）或 travel（游记）");
        Schemas.integer(s, "targetId", "攻略或游记的 id");
        Schemas.str(s, "content", "评论内容");
        return Schemas.required(s, "type", "targetId", "content");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String type = args.path("type").asText("").trim().toLowerCase();
        long targetId = args.path("targetId").asLong(0);
        String content = args.path("content").asText("").trim();
        if (targetId <= 0 || content.isEmpty()) {
            return ToolOutcome.error("targetId 和 content 不能为空");
        }

        String result;
        if ("strategy".equals(type)) {
            result = client.commentStrategy(targetId, content);
        } else if ("travel".equals(type)) {
            result = client.commentTravel(targetId, content);
        } else {
            return ToolOutcome.error("type 只能是 strategy 或 travel");
        }

        if (!"成功".equals(result)) return ToolOutcome.error(result);
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("type", type);
        root.put("targetId", targetId);
        root.put("result", result);
        root.put("text", "成功".equals(result)
                ? "评论已发布到" + ("strategy".equals(type) ? "攻略" : "游记") + " " + targetId + "。"
                : "评论发布失败：" + result);
        return ToolOutcome.of(root);
    }
}
