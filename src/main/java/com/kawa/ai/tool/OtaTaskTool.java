package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 查 OTA 升级任务：按任务号、VIN、状态、部件筛选
 */
@Component
public class OtaTaskTool implements AgentTool {

    private final OtaRepository repo;

    public OtaTaskTool(OtaRepository repo) {
        this.repo = repo;
    }

    @Override
    public String domain() {
        return "ota";
    }

    @Override
    public String name() {
        return "query_ota_task";
    }

    @Override
    public String description() {
        return "查询 OTA 升级任务。可以按任务号(taskId)查单条详情，也可以按 VIN、状态(成功/失败/升级中/已回滚)、"
                + "部件(TBOX/CDC/MCU/BMS/BCM)筛选列表。用户问「某台车升级怎么样了」「哪些任务失败了」时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.str(schema, "taskId", "任务号，例如 T20261121002；给了任务号就只查这一条");
        Schemas.str(schema, "vin", "车辆 VIN，可留空");
        Schemas.str(schema, "status", "任务状态，可留空");
        Schemas.str(schema, "partCode", "部件编码，例如 TBOX、MCU，可留空");
        Schemas.integer(schema, "limit", "列表条数，默认 10，最大 50");
        return schema;
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String taskId = args.path("taskId").asText("").trim();
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());

        // 单条详情
        if (!taskId.isEmpty()) {
            Map<String, Object> task = repo.findTask(taskId);
            if (task.isEmpty()) {
                root.put("error", "没有找到任务 " + taskId);
                root.put("text", "没有找到任务号 " + taskId + " 的记录。");
                return ToolOutcome.of(root);
            }
            root.set("item", Json.sub(task, "taskId", "vin", "partCode", "fromVersion", "toVersion",
                    "status", "progress", "failCode", "failReason", "startTime", "endTime"));
            root.put("text", describe(task));
            return ToolOutcome.of(root);
        }

        List<Map<String, Object>> tasks = repo.listTasks(args.path("vin").asText(""),
                args.path("status").asText(""), args.path("partCode").asText(""),
                args.path("limit").asInt(10));
        root.put("total", tasks.size());
        ArrayNode arr = root.putArray("items");
        StringBuilder plain = new StringBuilder();
        for (Map<String, Object> t : tasks) {
            arr.add(Json.sub(t, "taskId", "vin", "partCode", "fromVersion", "toVersion", "status",
                    "progress", "failCode", "failReason", "startTime"));
            plain.append(describe(t)).append('\n');
        }
        root.put("text", tasks.isEmpty() ? "没有匹配的升级任务。" : plain.toString());
        return ToolOutcome.of(root);
    }

    private static String describe(Map<String, Object> t) {
        StringBuilder sb = new StringBuilder();
        sb.append("任务 ").append(t.get("taskId"))
                .append("（").append(t.get("vin")).append(" / ").append(t.get("partCode")).append("）")
                .append(t.get("fromVersion")).append(" → ").append(t.get("toVersion"))
                .append("，状态：").append(t.get("status"));
        if (t.get("progress") != null) {
            sb.append("，进度 ").append(t.get("progress")).append('%');
        }
        if (t.get("failCode") != null) {
            sb.append("，故障码 ").append(t.get("failCode"));
        }
        if (t.get("failReason") != null) {
            sb.append("，原因：").append(t.get("failReason"));
        }
        return sb.toString();
    }
}
