package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.kb.KnowledgeBaseService;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 读一篇文档的正文（可按关键词取上下文）。
 *
 * <p>检索返回的是片段，用户追问细节或需要完整一段答案时用它。
 */
@Component
public class KbReadTool implements AgentTool {

    /** 单次最多返回的字符数 */
    private static final int MAX_CHARS = 4000;

    private final KnowledgeBaseService kb;

    public KbReadTool(KnowledgeBaseService kb) {
        this.kb = kb;
    }

    @Override
    public String domain() {
        return "*";
    }

    @Override
    public String name() {
        return "read_document";
    }

    @Override
    public String description() {
        return "按文档 id 读取正文原文，可用 keyword 定位到问题所在段落并取前后上下文。"
                + "当检索片段不够、需要完整答案或原文细节时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.integer(schema, "docId", "文档 id（list_documents 或检索结果里能拿到）");
        Schemas.str(schema, "keyword", "可选，定位关键词，例如「线程池」；不填则从开头取");
        Schemas.integer(schema, "maxChars", "返回的最大字符数，默认 4000");
        return Schemas.required(schema, "docId");
    }

    private static int toInt(Object v) { return v == null ? 0 : ((Number) v).intValue(); }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        long id = args.path("docId").asLong(0);
        String keyword = args.path("keyword").asText("").trim();
        int maxChars = Math.min(Math.max(args.path("maxChars").asInt(MAX_CHARS), 500), 8000);

        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("docId", id);

        Map<String, Object> doc = kb.read(id);
        if (doc.isEmpty()) {
            root.put("error", "没有找到文档 " + id);
            root.put("text", "没有找到 id 为 " + id + " 的文档。");
            return ToolOutcome.of(root);
        }
        String content = String.valueOf(doc.get("content"));
        root.put("name", String.valueOf(doc.get("name")));
        root.put("charCount", toInt(doc.get("charCount")));

        int start = 0;
        if (!keyword.isEmpty()) {
            int pos = content.indexOf(keyword);
            if (pos < 0) {
                pos = content.toLowerCase().indexOf(keyword.toLowerCase());
            }
            if (pos >= 0) {
                start = Math.max(0, pos - 600);
            }
        }
        int end = Math.min(content.length(), start + maxChars);
        String slice = content.substring(start, end);
        root.put("from", start);
        root.put("to", end);
        root.put("truncated", end < content.length());
        root.put("content", slice);
        root.put("text", "《" + doc.get("name") + "》正文节选（第 " + start + "~" + end + " 字）：\n" + slice);
        return ToolOutcome.of(root, java.util.List.of(Citation.builder()
                .docType("kb").sourceId(id)
                .title(String.valueOf(doc.get("name"))).url("/ai/?kb=" + id)
                .snippet(slice.substring(0, Math.min(slice.length(), 160))).build()));
    }
}
