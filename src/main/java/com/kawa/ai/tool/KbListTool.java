package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.kb.KnowledgeBaseService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 列出知识库里的文档
 */
@Component
public class KbListTool implements AgentTool {

    private final KnowledgeBaseService kb;

    public KbListTool(KnowledgeBaseService kb) {
        this.kb = kb;
    }

    @Override
    public String domain() {
        return "doc";
    }

    @Override
    public String name() {
        return "list_documents";
    }

    @Override
    public String description() {
        return "列出知识库中已导入的文档（文件名、类型、字数、切块数）。用户问「知识库里有什么」「导入了哪些文档」时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        return Schemas.schema();
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        List<Map<String, Object>> docs = kb.list();
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("total", docs.size());
        ArrayNode arr = root.putArray("items");
        StringBuilder plain = new StringBuilder();
        plain.append("知识库共 ").append(docs.size()).append(" 篇文档：\n");
        for (Map<String, Object> d : docs) {
            arr.add(Json.sub(d, "id", "name", "fileType", "sizeBytes", "charCount", "chunkCount", "createdAt"));
            plain.append("· #").append(d.get("id")).append(" ").append(d.get("name"))
                    .append("（").append(d.get("fileType")).append("，")
                    .append(d.get("charCount")).append(" 字，")
                    .append(d.get("chunkCount")).append(" 个切块）\n");
        }
        root.put("text", plain.toString());
        return ToolOutcome.of(root);
    }
}
