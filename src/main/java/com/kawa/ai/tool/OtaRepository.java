package com.kawa.ai.tool;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 车载 OTA 运维库的只读查询（车辆 / 部件版本 / 升级任务 / 故障码）。
 */
@Repository
public class OtaRepository {

    private final JdbcTemplate jdbc;

    public OtaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> findVehicle(String vin) {
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT vin, model, region, current_version AS \"currentVersion\", ota_status AS \"otaStatus\", "
                        + "last_update AS \"lastUpdate\" FROM ota_vehicle WHERE vin = ?", vin);
        return list.isEmpty() ? Collections.emptyMap() : new LinkedHashMap<>(list.get(0));
    }

    public List<Map<String, Object>> listComponents(String vin) {
        return jdbc.queryForList(
                "SELECT part_code AS \"partCode\", part_name AS \"partName\", current_version AS \"currentVersion\", "
                        + "target_version AS \"targetVersion\", upgrade_type AS \"upgradeType\", "
                        + "package_size AS \"packageSize\", status FROM ota_component WHERE vin = ? ORDER BY part_code", vin);
    }

    public Map<String, Object> findTask(String taskId) {
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT task_id AS \"taskId\", vin, part_code AS \"partCode\", from_version AS \"fromVersion\", "
                        + "to_version AS \"toVersion\", status, progress, fail_code AS \"failCode\", "
                        + "fail_reason AS \"failReason\", start_time AS \"startTime\", end_time AS \"endTime\" "
                        + "FROM ota_task WHERE task_id = ?", taskId);
        return list.isEmpty() ? Collections.emptyMap() : new LinkedHashMap<>(list.get(0));
    }

    public List<Map<String, Object>> listTasks(String vin, String status, String partCode, int limit) {
        StringBuilder sql = new StringBuilder("SELECT task_id AS \"taskId\", vin, part_code AS \"partCode\", "
                + "from_version AS \"fromVersion\", to_version AS \"toVersion\", status, progress, "
                + "fail_code AS \"failCode\", fail_reason AS \"failReason\", start_time AS \"startTime\" "
                + "FROM ota_task WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (notBlank(vin)) {
            sql.append(" AND vin = ?");
            args.add(vin.trim());
        }
        if (notBlank(status)) {
            sql.append(" AND status = ?");
            args.add(status.trim());
        }
        if (notBlank(partCode)) {
            sql.append(" AND part_code = ?");
            args.add(partCode.trim().toUpperCase());
        }
        sql.append(" ORDER BY start_time DESC LIMIT ?");
        args.add(Math.max(1, Math.min(50, limit)));
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    public Map<String, Object> findFaultCode(String code) {
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT code, part_code AS \"partCode\", level, title, cause, solution "
                        + "FROM ota_fault_code WHERE UPPER(code) = UPPER(?)", code);
        return list.isEmpty() ? Collections.emptyMap() : new LinkedHashMap<>(list.get(0));
    }

    public List<Map<String, Object>> searchFaultCodes(String keyword, String partCode, int limit) {
        StringBuilder sql = new StringBuilder("SELECT code, part_code AS \"partCode\", level, title, cause, solution "
                + "FROM ota_fault_code WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (notBlank(keyword)) {
            sql.append(" AND (code LIKE ? OR title LIKE ? OR cause LIKE ? OR solution LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like);
            args.add(like);
            args.add(like);
            args.add(like);
        }
        if (notBlank(partCode)) {
            sql.append(" AND part_code = ?");
            args.add(partCode.trim().toUpperCase());
        }
        sql.append(" ORDER BY level, code LIMIT ?");
        args.add(Math.max(1, Math.min(30, limit)));
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /** 运维概览：任务状态分布 + 车辆状态分布 */
    public Map<String, Object> overview() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("vehicleTotal", count("SELECT COUNT(*) FROM ota_vehicle"));
        map.put("vehicleFailing", count("SELECT COUNT(*) FROM ota_vehicle WHERE ota_status = '升级失败'"));
        map.put("taskTotal", count("SELECT COUNT(*) FROM ota_task"));
        map.put("taskFailed", count("SELECT COUNT(*) FROM ota_task WHERE status = '失败'"));
        map.put("taskRunning", count("SELECT COUNT(*) FROM ota_task WHERE status IN ('下载中','校验中','升级中')"));
        map.put("faultCodeTotal", count("SELECT COUNT(*) FROM ota_fault_code"));
        map.put("docTotal", count("SELECT COUNT(*) FROM ota_doc"));
        map.put("failedByPart", jdbc.queryForList(
                "SELECT part_code AS \"partCode\", COUNT(*) AS cnt FROM ota_task WHERE status='失败' GROUP BY part_code"));
        return map;
    }

    private long count(String sql) {
        try {
            Long v = jdbc.queryForObject(sql, Long.class);
            return v == null ? 0 : v;
        } catch (Exception e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ 网络监控

    /** 该车最近一次失败任务的开始时间，作为「当时」的默认查询时刻 */
    public Timestamp lastFailTime(String vin) {
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT start_time FROM ota_task WHERE vin = ? AND status = '失败' "
                        + "ORDER BY start_time DESC LIMIT 1", vin);
        if (!list.isEmpty() && list.get(0).get("start_time") != null) {
            Object v = list.get(0).get("start_time");
            if (v instanceof Timestamp) {
                return (Timestamp) v;
            }
            try {
                return Timestamp.valueOf(v.toString());
            } catch (Exception ignored) {
                // 落到下面的兜底
            }
        }
        List<Map<String, Object>> latest = jdbc.queryForList(
                "SELECT ts FROM ota_network_monitor WHERE vin = ? ORDER BY ts DESC LIMIT 1", vin);
        if (!latest.isEmpty() && latest.get(0).get("ts") instanceof Timestamp) {
            return (Timestamp) latest.get(0).get("ts");
        }
        return null;
    }

    /**
     * 解析查询时间：支持 yyyy-MM-dd HH:mm[:ss]、yyyy-MM-dd、HH:mm；空则取失败任务时间。
     */
    public Timestamp resolveTime(String vin, String timeText) {
        if (timeText == null || timeText.trim().isEmpty()) {
            return lastFailTime(vin);
        }
        String t = timeText.trim();
        try {
            if (t.matches("\\d{1,2}:\\d{2}(:\\d{2})?")) {
                Timestamp base = lastFailTime(vin);
                java.time.LocalDate day = base == null
                        ? java.time.LocalDate.now()
                        : base.toLocalDateTime().toLocalDate();
                String norm = (t.length() == 4 ? "0" + t : t);
                if (norm.length() == 5) {
                    norm = norm + ":00";
                }
                return Timestamp.valueOf(java.time.LocalDateTime.of(day, java.time.LocalTime.parse(norm)));
            }
            if (t.matches("\\d{4}-\\d{2}-\\d{2}")) {
                return Timestamp.valueOf(t + " 00:00:00");
            }
            if (t.matches("\\d{4}-\\d{2}-\\d{2} \\d{1,2}:\\d{2}")) {
                return Timestamp.valueOf(t + ":00");
            }
            return Timestamp.valueOf(t);
        } catch (Exception e) {
            return lastFailTime(vin);
        }
    }

    /** 取 center 前后 minutes 分钟内的采样 */
    public List<Map<String, Object>> networkAround(String vin, Timestamp center, int minutes) {
        Timestamp from = new Timestamp(center.getTime() - minutes * 60_000L);
        Timestamp to = new Timestamp(center.getTime() + minutes * 60_000L);
        return jdbc.queryForList(
                "SELECT ts, network_type AS \"networkType\", operator, rsrp, sinr, "
                        + "downlink_kbps AS \"downlinkKbps\", uplink_kbps AS \"uplinkKbps\", "
                        + "loss_rate AS \"lossRate\", cell_id AS \"cellId\" "
                        + "FROM ota_network_monitor WHERE vin = ? AND ts BETWEEN ? AND ? ORDER BY ts",
                vin, from, to);
    }

    /** 运维平台网络监控入口（演示地址，真实平台按内网域名替换） */
    public String monitorUrl(String vin, Timestamp center) {
        String ts = new java.text.SimpleDateFormat("yyyyMMddHHmm").format(center);
        return "https://ota-ops.local/vehicle/" + vin + "/network?ts=" + ts;
    }


    private static boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }
}
