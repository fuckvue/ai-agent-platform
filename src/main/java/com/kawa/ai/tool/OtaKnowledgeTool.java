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
 * OTA 运维知识库检索（手册 / 历史工单 / FAQ / 故障码说明）
 */
@Component
public class OtaKnowledgeTool implements AgentTool {

    private final RagService ragService;

    public OtaKnowledgeTool(RagService ragService) {
        this.ragService = ragService;
    }

    @Override
    public String domain() {
        return "ota";
    }

    @Override
    public String name() {
        return "search_ota_knowledge";
    }

    @Override
    public String description() {
        return "在 OTA 运维知识库和当前租户导入的文档（Word / PDF / TXT / MD）中检索升级作业手册、历史工单案例、常见问题、故障码说明。"
                + "当用户问升级流程、SOP、某个现象怎么排查、升级失败怎么处理时，先调用本工具。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.str(schema, "query", "检索内容，例如「TBOX 差分升级流程」「升级卡在 62% 怎么排查」");
        Schemas.integer(schema, "topK", "返回条数，默认 5，最大 10");
        return Schemas.required(schema, "query");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String query = args.path("query").asText("").trim();
        int topK = Math.min(Math.max(args.path("topK").asInt(5), 1), 10);

        List<Hit> hits = ragService.search(query, topK);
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
            h.put("docType", hit.getChunk().getDocType());
            h.put("title", hit.getChunk().getTitle());
            h.put("partCode", hit.getChunk().getDestName());
            h.put("snippet", hit.getSnippet());
            h.put("score", hit.getScore());

            plain.append("· ").append(hit.getChunk().getTitle()).append('\n')
                    .append("  ").append(hit.getSnippet()).append('\n');

            citations.add(Citation.builder()
                    .docType(hit.getChunk().getDocType())
                    .title(hit.getChunk().getTitle())
                    .destName(hit.getChunk().getDestName())
                    .url(hit.getChunk().getUrl())
                    .snippet(hit.getSnippet())
                    .build());
        }
        root.put("text", plain.length() == 0 ? "知识库里没有相关文档。" : plain.toString());
        return ToolOutcome.of(root, citations);
    }
}
