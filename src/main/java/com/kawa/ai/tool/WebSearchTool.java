package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.websearch.WebSearchService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 联网搜索（所有领域都可用）。
 *
 * <p>知识库覆盖不到、或用户明确要求联网时使用；结果带 URL，回答里可以给出处。
 */
@Component
public class WebSearchTool implements AgentTool {

    private final WebSearchService web;

    public WebSearchTool(WebSearchService web) {
        this.web = web;
    }

    /** "*" = 所有领域都可注册 */
    @Override
    public String domain() {
        return "*";
    }

    @Override
    public String name() {
        return "web_search";
    }

    @Override
    public String description() {
        return "联网搜索最新信息。当知识库没有覆盖、问题涉及最新版本/新闻/时效性内容，"
                + "或用户明确要求联网时使用。返回标题、链接与摘要；需要正文时再用 fetch_web_page。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.str(schema, "query", "搜索关键词，例如「Spring Boot 3.2 新特性」");
        Schemas.integer(schema, "limit", "返回条数，默认 5，最大 10");
        return Schemas.required(schema, "query");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String query = args.path("query").asText("").trim();
        int limit = Math.min(Math.max(args.path("limit").asInt(5), 1), 10);

        List<WebSearchService.WebResult> list = web.search(query, limit);
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("query", query);
        root.put("total", list.size());

        ArrayNode arr = root.putArray("results");
        List<Citation> citations = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        for (WebSearchService.WebResult r : list) {
            ObjectNode n = arr.addObject();
            n.put("title", r.getTitle());
            n.put("url", r.getUrl());
            n.put("snippet", r.getSnippet());
            plain.append("· ").append(r.getTitle()).append('\n')
                    .append("  ").append(r.getUrl()).append('\n')
                    .append("  ").append(r.getSnippet()).append("\n\n");
            citations.add(Citation.builder()
                    .docType("web")
                    .title(r.getTitle())
                    .url(r.getUrl())
                    .snippet(r.getSnippet())
                    .build());
        }
        root.put("text", list.isEmpty()
                ? "联网搜索没有返回结果（可能是网络不通或关键词太窄），可以换个说法再试。"
                : plain.toString());
        return ToolOutcome.of(root, citations);
    }
}
