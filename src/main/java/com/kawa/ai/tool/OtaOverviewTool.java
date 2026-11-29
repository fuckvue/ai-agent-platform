package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * OTA 运维概览：车辆/任务/故障码/文档的规模与失败分布
 */
@Component
public class OtaOverviewTool implements AgentTool {

    private final OtaRepository repo;

    public OtaOverviewTool(OtaRepository repo) {
        this.repo = repo;
    }

    @Override
    public String domain() {
        return "ota";
    }

    @Override
    public String name() {
        return "ota_overview";
    }

    @Override
    public String description() {
        return "查询 OTA 运维整体情况：车辆总数、升级失败车辆数、任务总数与失败/进行中数量、故障码数量、文档数量，"
                + "以及失败任务按部件的分布。用户问「现在有多少失败任务」「整体情况怎么样」时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        return Schemas.schema();
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        Map<String, Object> ov = repo.overview();
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.set("stats", Json.MAPPER.valueToTree(ov));

        StringBuilder plain = new StringBuilder();
        plain.append("车辆 ").append(ov.get("vehicleTotal")).append(" 台，其中升级失败 ")
                .append(ov.get("vehicleFailing")).append(" 台；");
        plain.append("升级任务 ").append(ov.get("taskTotal")).append(" 个，失败 ")
                .append(ov.get("taskFailed")).append(" 个，进行中 ")
                .append(ov.get("taskRunning")).append(" 个；");
        plain.append("故障码 ").append(ov.get("faultCodeTotal")).append(" 条，运维文档 ")
                .append(ov.get("docTotal")).append(" 篇。");
        Object byPart = ov.get("failedByPart");
        if (byPart instanceof List && !((List<?>) byPart).isEmpty()) {
            plain.append("\n失败任务按部件分布：");
            for (Object o : (List<?>) byPart) {
                Map<?, ?> m = (Map<?, ?>) o;
                plain.append(m.get("partCode")).append(" ").append(m.get("cnt")).append(" 个；");
            }
        }
        root.put("text", plain.toString());
        return ToolOutcome.of(root);
    }
}
