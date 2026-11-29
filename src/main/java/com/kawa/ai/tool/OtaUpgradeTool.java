package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;

/**
 * 下发 OTA 升级任务 —— 写操作，需要 operator 及以上角色，且必须人工审批。
 *
 * <p>用它来演示治理层的三条线：权限（viewer 调不了）、审批（operator 要人点确认）、
 * 副作用（真的会往 ota_task 里插一条记录）。
 */
@Component
public class OtaUpgradeTool implements AgentTool {

    private final JdbcTemplate jdbc;

    public OtaUpgradeTool(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String domain() {
        return "ota";
    }

    @Override
    public boolean writeOperation() {
        return true;
    }

    @Override
    public String requiredRole() {
        return "operator";
    }

    @Override
    public String name() {
        return "trigger_ota_upgrade";
    }

    @Override
    public String description() {
        return "给指定车辆下发 OTA 升级任务（写操作，会创建真实任务记录，需人工审批）。"
                + "用户明确要求「执行升级/下发升级任务」时才调用；只是查询不要调用。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.str(schema, "vin", "车辆 VIN");
        Schemas.str(schema, "partCode", "部件编码，如 TBOX / MCU");
        Schemas.str(schema, "toVersion", "目标版本，如 V2.2.0");
        return Schemas.required(schema, "vin", "partCode", "toVersion");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String vin = args.path("vin").asText("").trim().toUpperCase();
        String part = args.path("partCode").asText("").trim().toUpperCase();
        String toVersion = args.path("toVersion").asText("").trim();

        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());

        if (vin.isEmpty() || part.isEmpty() || toVersion.isEmpty()) {
            root.put("text", "参数不完整：需要 vin、partCode、toVersion。");
            return ToolOutcome.error("参数不完整");
        }

        String approval = com.kawa.ai.governance.ApprovalExecution.key();
        String taskId = "T" + (approval == null ? java.util.UUID.randomUUID().toString() : approval);
        try {
            jdbc.update("INSERT INTO ota_task(task_id, vin, part_code, from_version, to_version, status, progress,"
                            + " fail_code, fail_reason, start_time, end_time) VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                    taskId, vin, part, "current", toVersion, "待下发", 0, null, null,
                    new Timestamp(System.currentTimeMillis()), null);
        } catch (Exception e) {
            root.put("text", "下发失败：" + e.getMessage());
            return ToolOutcome.error("下发失败: " + e.getMessage());
        }

        root.put("taskId", taskId);
        root.put("text", "已下发升级任务 " + taskId + "：" + vin + " 的 " + part + " 升级到 " + toVersion
                + "，当前状态：待下发。");
        return ToolOutcome.of(root);
    }
}
