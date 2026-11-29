package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 查车辆在某个时间点的网络情况，并给出运维平台网络监控入口。
 *
 * <p>典型排障链路：日志里报 E1042（下载超时）→ 定位到 TBOX 的下载阶段 →
 * 查这台车当时（比如 15:32）的信号、丢包、上下行速率 → 判断是不是弱网导致的失败，
 * 同时把网络监控页面的地址带出来，省得再去运维平台翻一遍。
 */
@Component
public class OtaNetworkTool implements AgentTool {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final OtaRepository repo;

    public OtaNetworkTool(OtaRepository repo) {
        this.repo = repo;
    }

    @Override
    public String domain() {
        return "ota";
    }

    @Override
    public String name() {
        return "query_network_status";
    }

    @Override
    public String description() {
        return "查询车辆在某个时间点前后的网络监控数据（信号强度、丢包率、上下行速率、运营商、基站），"
                + "并返回运维平台网络监控入口地址。当需要判断升级失败是否由弱网导致、"
                + "或用户问「这台车当时网络怎么样」「帮我调一下网络监控」时使用。"
                + "time 可以写 yyyy-MM-dd HH:mm:ss，也可以只写 HH:mm；不写则取该车最近一次失败任务的开始时间。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode schema = Schemas.schema();
        Schemas.str(schema, "vin", "车辆 VIN");
        Schemas.str(schema, "time", "查询时间，例如 2026-11-21 15:32:00 或 15:32；不填取失败任务时间");
        return Schemas.required(schema, "vin");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String vin = args.path("vin").asText("").trim().toUpperCase();
        String timeText = args.path("time").asText("").trim();

        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("vin", vin);

        Map<String, Object> vehicle = repo.findVehicle(vin);
        if (vehicle.isEmpty()) {
            root.put("error", "没有找到 VIN 为 " + vin + " 的车辆");
            root.put("text", "没有找到 VIN " + vin + " 的车辆。");
            return ToolOutcome.of(root);
        }

        Timestamp center = repo.resolveTime(vin, timeText);
        if (center == null) {
            root.put("error", "没有可用的时间点");
            root.put("text", "这辆车没有失败任务，也没给出查询时间，请指定 time。");
            return ToolOutcome.of(root);
        }

        List<Map<String, Object>> rows = repo.networkAround(vin, center, 15);
        String monitorUrl = repo.monitorUrl(vin, center);
        root.put("centerTime", center.toString());
        root.put("monitorUrl", monitorUrl);
        root.put("sampled", rows.size());

        ArrayNode arr = root.putArray("samples");
        StringBuilder plain = new StringBuilder();
        plain.append("车辆 ").append(vin).append(" 在 ").append(TS.format(center.toLocalDateTime()))
                .append(" 前后 15 分钟的网络采样（共 ").append(rows.size()).append(" 条）：\n");
        for (Map<String, Object> r : rows) {
            arr.add(Json.sub(r, "ts", "networkType", "operator", "rsrp", "sinr",
                    "downlinkKbps", "uplinkKbps", "lossRate", "cellId"));
            plain.append("· ").append(ts(r.get("ts")))
                    .append("  ").append(r.get("networkType")).append("/").append(r.get("operator"))
                    .append("  信号 ").append(r.get("rsrp")).append("dBm / SINR ").append(r.get("sinr"))
                    .append("dB  下行 ").append(r.get("downlinkKbps")).append("kbps")
                    .append("  丢包 ").append(r.get("lossRate")).append("%\n");
        }
        if (rows.isEmpty()) {
            plain.append("（该时段没有采样数据）\n");
        }
        plain.append("运维平台网络监控：").append(monitorUrl);
        root.put("text", plain.toString());
        return ToolOutcome.of(root);
    }

    private static String ts(Object v) {
        if (v == null) {
            return "";
        }
        String s = v.toString();
        return s.length() >= 19 ? s.substring(0, 19) : s;
    }
}
