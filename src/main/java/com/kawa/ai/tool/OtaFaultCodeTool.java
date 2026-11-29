package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 故障码查询：按码精确查，或按关键词/部件模糊搜
 */
@Component
public class OtaFaultCodeTool implements AgentTool {

    private final OtaRepository repo;

    public OtaFaultCodeTool(OtaRepository repo) {
        this.repo = repo;
    }

    @Override
    public String domain() {
        return "ota";
    }

    @Override
    public String name() {
        return "query_fault_code";
    }

    @Override
    public String description() {
        return "查询 OTA 故障码。给 code 就是精确查（返回等级、可能原因、处理建议）；"
                + "给 keyword 或 partCode 就是模糊搜。用户提到 E1041 这类故障码、或问「TBOX 有哪些常见故障」时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.str(schema, "code", "故障码，例如 E1041");
        Schemas.str(schema, "keyword", "关键词，例如 校验失败、超时，可留空");
        Schemas.str(schema, "partCode", "部件编码，例如 TBOX，可留空");
        Schemas.integer(schema, "limit", "列表条数，默认 10，最大 30");
        return schema;
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String code = args.path("code").asText("").trim();
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());

        if (!code.isEmpty()) {
            Map<String, Object> fc = repo.findFaultCode(code);
            if (fc.isEmpty()) {
                root.put("error", "没有找到故障码 " + code);
                root.put("text", "没有找到故障码 " + code + "，可以试试按关键词搜索。");
                return ToolOutcome.of(root);
            }
            root.set("item", Json.sub(fc, "code", "partCode", "level", "title", "cause", "solution"));
            root.put("text", describe(fc));
            return ToolOutcome.of(root);
        }

        List<Map<String, Object>> list = repo.searchFaultCodes(args.path("keyword").asText(""),
                args.path("partCode").asText(""), args.path("limit").asInt(10));
        root.put("total", list.size());
        ArrayNode arr = root.putArray("items");
        StringBuilder plain = new StringBuilder();
        for (Map<String, Object> fc : list) {
            arr.add(Json.sub(fc, "code", "partCode", "level", "title", "cause", "solution"));
            plain.append(describe(fc)).append('\n');
        }
        root.put("text", list.isEmpty() ? "没有匹配的故障码。" : plain.toString());
        return ToolOutcome.of(root);
    }

    private static String describe(Map<String, Object> fc) {
        return fc.get("code") + "（" + fc.get("level") + "，" + fc.get("partCode") + "）" + fc.get("title")
                + "\n  可能原因：" + fc.get("cause")
                + "\n  处理建议：" + fc.get("solution");
    }
}
