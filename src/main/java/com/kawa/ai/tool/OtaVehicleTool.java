package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 按 VIN 查车辆当前状态与各部件版本
 */
@Component
public class OtaVehicleTool implements AgentTool {

    private final OtaRepository repo;

    public OtaVehicleTool(OtaRepository repo) {
        this.repo = repo;
    }

    @Override
    public String domain() {
        return "ota";
    }

    @Override
    public String name() {
        return "get_vehicle_info";
    }

    @Override
    public String description() {
        return "根据 VIN 查询车辆信息（车型、区域、整车版本、OTA 状态）以及各部件当前版本、目标版本、升级方式。"
                + "用户提供 VIN 或问「这台车现在什么版本」「哪些部件待升级」时使用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.str(schema, "vin", "车辆 VIN，例如 LDC613P23R1000002");
        return Schemas.required(schema, "vin");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String vin = args.path("vin").asText("").trim().toUpperCase();
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("vin", vin);

        Map<String, Object> vehicle = repo.findVehicle(vin);
        if (vehicle.isEmpty()) {
            root.put("error", "没有找到 VIN 为 " + vin + " 的车辆");
            root.put("text", "没有找到 VIN " + vin + " 的车辆，请确认 VIN 是否正确。");
            return ToolOutcome.of(root);
        }

        root.set("vehicle", Json.sub(vehicle, "vin", "model", "region", "currentVersion", "otaStatus", "lastUpdate"));
        List<Map<String, Object>> components = repo.listComponents(vin);
        ArrayNode arr = root.putArray("components");
        StringBuilder plain = new StringBuilder();
        plain.append("车辆 ").append(vin).append("（").append(vehicle.get("model")).append("，")
                .append(vehicle.get("region")).append("）整车版本 ").append(vehicle.get("currentVersion"))
                .append("，当前状态：").append(vehicle.get("otaStatus")).append("\n部件版本：\n");
        for (Map<String, Object> c : components) {
            arr.add(Json.sub(c, "partCode", "partName", "currentVersion", "targetVersion", "upgradeType",
                    "packageSize", "status"));
            plain.append("· ").append(c.get("partCode")).append(" ").append(c.get("partName"))
                    .append("：").append(c.get("currentVersion"))
                    .append(" → ").append(c.get("targetVersion"))
                    .append("（").append(c.get("upgradeType")).append("，")
                    .append(c.get("status")).append("）\n");
        }
        root.put("text", plain.toString());
        return ToolOutcome.of(root);
    }
}
