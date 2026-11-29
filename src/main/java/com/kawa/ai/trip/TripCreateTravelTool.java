package com.kawa.ai.trip;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.Json;
import com.kawa.ai.tool.Schemas;
import com.kawa.ai.tool.ToolOutcome;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 写游记：调用 trip 的 POST /article/travels/save 真实落库。
 */
@Component
public class TripCreateTravelTool implements AgentTool {

    private final TripApiClient client;

    public TripCreateTravelTool(TripApiClient client) {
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
        // 普通用户也能发自己的游记
        return "viewer";
    }

    @Override
    public String name() {
        return "trip_create_travel";
    }

    @Override
    public String description() {
        return "发布一篇游记到网站（写操作，会真正创建内容）。需要 title 和 content；"
                + "用户说「帮我写一篇游记」「把这次旅行发上去」时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode s = Schemas.schema();
        Schemas.str(s, "title", "游记标题");
        Schemas.str(s, "content", "游记正文，可用 HTML 或纯文本");
        Schemas.str(s, "summary", "摘要，可空，不填取正文前 80 字");
        Schemas.str(s, "destName", "目的地名称，如 广州，可空");
        Schemas.integer(s, "day", "旅行天数，可空");
        Schemas.integer(s, "avgConsume", "人均消费，可空");
        return Schemas.required(s, "title", "content");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String title = args.path("title").asText("").trim();
        String content = args.path("content").asText("").trim();
        if (title.isEmpty() || content.isEmpty()) {
            return ToolOutcome.error("标题和正文都不能为空");
        }
        String summary = args.path("summary").asText("").trim();
        if (summary.isEmpty()) {
            summary = content.length() > 80 ? content.substring(0, 80) : content;
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("summary", summary);
        body.put("destName", args.path("destName").asText(""));
        body.put("day", args.path("day").asInt(0));
        // 作者就是当前登录用户
        com.kawa.ai.auth.AuthUser me = com.kawa.ai.auth.AuthContext.get();
        if (me != null && me.getUserId() != null) {
            body.put("authorId", me.getUserId());
        }
        body.put("avgConsume", args.path("avgConsume").asInt(0));
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("content", "<p>" + content + "</p>");
        body.put("content", inner);

        JsonNode saved = client.createTravel(body);
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        if (saved == null || saved.path("id").asLong(0) <= 0) {
            root.put("text", "游记发布失败，trip 服务可能不可用。");
            return ToolOutcome.error("发布失败");
        }
        long id = saved.path("id").asLong();
        root.put("travelId", id);
        root.put("title", title);
        root.put("text", "游记已发布，id=" + id + "，标题《" + title + "》。");
        return ToolOutcome.of(root);
    }
}
