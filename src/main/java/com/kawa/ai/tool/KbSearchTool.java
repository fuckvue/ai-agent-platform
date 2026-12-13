package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.rag.Hit;
import com.kawa.ai.rag.RagService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 文档知识库检索（RAG）。
 */
@Component
public class KbSearchTool implements AgentTool {

    private final RagService ragService;

    public KbSearchTool(RagService ragService) {
        this.ragService = ragService;
    }

    @Override
    public String domain() {
        return "*";
    }

    @Override
    public String name() {
        return "search_knowledge_base";
    }

    @Override
    public String description() {
        return "在已导入的文档知识库（用户上传的 Word / PDF / TXT，例如 Java 面试题总结）中做混合检索。"
                + "任何需要引用文档内容回答的问题，都先调用本工具；返回原文片段与所属文档名。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.str(schema, "query", "检索内容，尽量用问题里的关键词，例如「线程池核心参数」「HashMap 扩容」");
        Schemas.integer(schema, "topK", "返回条数，默认 6，最大 12");
        return Schemas.required(schema, "query");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String query = args.path("query").asText("").trim();
        int topK = Math.min(Math.max(args.path("topK").asInt(6), 1), 12);

        List<Hit> hits = ragService.searchUploadedDocuments(query, topK);
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("query", query);
        root.put("total", hits.size());

        ArrayNode arr = root.putArray("hits");
        List<Citation> citations = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        for (Hit hit : hits) {
            if (hit.getChunk() == null) {
                continue;
            }
            ObjectNode h = arr.addObject();
            h.put("docId", String.valueOf(parseId(hit.getChunk().getDocId())));
            h.put("docName", hit.getChunk().getTitle());
            h.put("snippet", hit.getSnippet());
            h.put("score", hit.getScore());

            plain.append("【").append(hit.getChunk().getTitle()).append("】\n")
                    .append(hit.getSnippet()).append("\n\n");

            citations.add(Citation.builder()
                    .docType("kb")
                    .sourceId(parseId(hit.getChunk().getDocId()))
                    .title(hit.getChunk().getTitle())
                    .url(hit.getChunk().getUrl())
                    .snippet(hit.getSnippet())
                    .build());
        }
        root.put("text", plain.length() == 0 ? "知识库里没有检索到相关内容。" : plain.toString());
        return ToolOutcome.of(root, citations);
    }

    private static Long parseId(String docId) {
        try {
            int i = docId == null ? -1 : docId.indexOf(':');
            return i < 0 ? null : Long.parseLong(docId.substring(i + 1));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
