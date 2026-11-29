package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.websearch.WebSearchService;
import org.springframework.stereotype.Component;

/**
 * 抓取网页正文（配合 web_search 使用）
 */
@Component
public class WebFetchTool implements AgentTool {

    private final WebSearchService web;

    public WebFetchTool(WebSearchService web) {
        this.web = web;
    }

    @Override
    public String domain() {
        return "*";
    }

    @Override
    public String name() {
        return "fetch_web_page";
    }

    @Override
    public String description() {
        return "抓取指定网页的正文文本（最多 6000 字）。web_search 只给摘要，需要细节或代码示例时用它。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.str(schema, "url", "网页地址，必须以 http:// 或 https:// 开头");
        return Schemas.required(schema, "url");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String url = args.path("url").asText("").trim();
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("url", url);

        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            root.put("error", "url 不合法");
            root.put("text", "url 必须以 http:// 或 https:// 开头。");
            return ToolOutcome.of(root);
        }
        String text = web.fetch(url);
        if (text.isEmpty()) {
            root.put("error", "抓取失败");
            root.put("text", "页面抓取失败或被拒绝（" + url + "），可以换一个来源。");
            return ToolOutcome.of(root);
        }
        root.put("length", text.length());
        root.put("text", "网页正文（" + url + "）：\n" + text);
        return ToolOutcome.of(root);
    }
}
