package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.llm.ChatModel;
import com.kawa.ai.llm.LlmCompletion;
import com.kawa.ai.llm.LlmMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 问数：自然语言 → SQL → 只读执行 → 表格结果。
 *
 * <p>护栏（生成 SQL 不难，难的是不让它闯祸）：
 * <ul>
 *   <li>只允许 SELECT，出现写/DDL 关键字直接拒绝</li>
 *   <li>表名必须在白名单里</li>
 *   <li>强制 LIMIT，最多 200 行；语句超时 5 秒</li>
 *   <li>执行失败把数据库报错回喂模型，自动重试一次</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "trip.ai.nl2sql", name = "enabled", havingValue = "true")
public class SqlQueryTool implements AgentTool {

    private static final String[] ALLOWED_TABLES = {
            "ota_vehicle", "ota_component", "ota_task", "ota_fault_code",
            "ota_doc", "ota_network_monitor"
    };

    private static final String[] FORBIDDEN = {
            "insert", "update", "delete", "drop", "alter", "create", "truncate",
            "merge", "grant", "revoke", "call", "exec", "into outfile"
    };

    private static final String SCHEMA = ""
            + "ota_vehicle(vin, model, region, software_version, ota_status, last_report_time)\n"
            + "ota_component(vin, part_code, part_name, current_version)\n"
            + "ota_task(task_id, vin, part_code, from_version, to_version, status, progress,"
            + " fail_code, fail_reason, start_time, end_time)\n"
            + "ota_fault_code(code, part_code, level, title, cause, solution)\n"
            + "ota_doc(id, doc_type, title, content, vin, fault_code, create_time)\n"
            + "ota_network_monitor(vin, ts, signal, latency_ms, packet_loss, network_type)\n"
            + "\n状态取值：ota_task.status ∈ 成功/失败/进行中/待下发；ota_vehicle.ota_status ∈ 空闲/升级中/升级失败；"
            + "ota_fault_code.level ∈ P0/P1/P2";

    private static final String PROMPT = ""
            + "你是 SQL 生成器。根据下面的表结构和问题，生成一条 MySQL 语法的 SELECT 语句。\n"
            + "要求：\n"
            + "1. 只输出 SQL，不要解释、不要 markdown 代码块；\n"
            + "2. 只能查询下面出现的表；\n"
            + "3. 必须带 LIMIT（不超过 200）；\n"
            + "4. 时间字段用 DATE_FORMAT 或直接比较；字符串值要加引号；\n"
            + "5. 需要聚合时用 GROUP BY + 聚合函数，列名用英文别名。\n\n"
            + "表结构：\n" + SCHEMA + "\n\n";

    private final List<ChatModel> models;
    private final JdbcTemplate jdbc;

    public SqlQueryTool(List<ChatModel> models,
                        @Value("${trip.ai.nl2sql.jdbc-url}") String url,
                        @Value("${trip.ai.nl2sql.jdbc-user}") String user,
                        @Value("${trip.ai.nl2sql.jdbc-password}") String password) {
        this.models = models;
        // A separate, read-only database identity isolates generated SQL from platform data.
        this.jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
    }

    @Override
    public String domain() {
        return "*";
    }

    @Override
    public String name() {
        return "query_database";
    }

    @Override
    public String description() {
        return "把自然语言统计问题转成 SQL 并只读执行（问数）。适合「有多少」「哪个最多」「按X统计」这类聚合问题；"
                + "查单台车/单条记录请用对应业务工具。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode s = Schemas.schema();
        Schemas.str(s, "question", "统计口径，例如：按部件统计升级失败率，只算失败和成功的任务");
        Schemas.integer(s, "limit", "最多返回行数，默认 20，上限 200");
        return Schemas.required(s, "question");
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String question = args.path("question").asText("").trim();
        int limit = Math.max(1, Math.min(args.path("limit").asInt(20), 200));
        if (question.isEmpty()) {
            return ToolOutcome.error("question 不能为空");
        }
        ChatModel model = firstAvailable();
        if (model == null) {
            return ToolOutcome.error("没有可用的大模型，无法生成 SQL");
        }

        String sql = null;
        String lastError = null;
        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());
        root.put("question", question);

        for (int attempt = 0; attempt < 2; attempt++) {
            String prompt = attempt == 0 ? PROMPT + "问题：" + question
                    : PROMPT + "问题：" + question + "\n\n上次生成的 SQL：\n" + sql
                    + "\n执行报错：" + lastError + "\n请修正后只输出 SQL。";
            try {
                LlmCompletion c = model.complete(
                        java.util.Collections.singletonList(LlmMessage.user(prompt)),
                        java.util.Collections.emptyList());
                sql = clean(c == null ? null : c.getContent());
            } catch (Exception e) {
                return ToolOutcome.error("生成 SQL 失败: " + e.getMessage());
            }
            String reject = validate(sql);
            if (reject != null) {
                lastError = reject;
                continue;
            }
            sql = ensureLimit(sql, limit);
            try {
                List<Map<String, Object>> rows = execute(sql);
                root.put("sql", sql);
                ArrayNode arr = root.putArray("rows");
                for (Map<String, Object> r : rows) {
                    ObjectNode n = arr.addObject();
                    r.forEach((k, v) -> n.putPOJO(k, v));
                }
                root.put("rowCount", rows.size());
                root.put("text", "查询成功，返回 " + rows.size() + " 行。SQL: " + sql);
                return ToolOutcome.of(root);
            } catch (Exception e) {
                lastError = e.getMessage();
                log.warn("问数执行失败: {} | SQL: {}", lastError, sql);
            }
        }
        root.put("sql", sql);
        root.put("error", lastError);
        root.put("text", "查询失败：" + lastError + "（已重试一次，SQL: " + sql + "）");
        return ToolOutcome.error("查询失败: " + lastError);
    }

    // ------------------------------------------------------------ 内部

    private ChatModel firstAvailable() {
        for (ChatModel m : models) {
            if (m.available() && !"rule-based-fallback".equals(m.name())) {
                return m;
            }
        }
        return null;
    }

    /** 去掉 markdown 代码块、分号、多余空白 */
    private static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.startsWith("```")) {
            int i = s.indexOf('\n');
            s = i > 0 ? s.substring(i + 1) : s;
            int j = s.lastIndexOf("```");
            if (j >= 0) {
                s = s.substring(0, j);
            }
        }
        s = s.replace(";", " ").replace("\n", " ").trim();
        return s;
    }

    /** 返回 null 表示通过，否则是拒绝原因 */
    private static String validate(String sql) {
        if (sql == null || sql.isEmpty()) {
            return "生成的 SQL 为空";
        }
        String low = sql.toLowerCase(Locale.ROOT);
        if (!low.startsWith("select")) {
            return "只允许 SELECT 语句";
        }
        for (String bad : FORBIDDEN) {
            if (Pattern.compile("\\b" + bad + "\\b").matcher(low).find()) {
                return "SQL 含禁止关键字: " + bad;
            }
        }
        Pattern tableRef = Pattern.compile("\\b(?:from|join)\\s+([a-z_][a-z0-9_]*)", Pattern.CASE_INSENSITIVE);
        Matcher m = tableRef.matcher(low);
        while (m.find()) {
            String t = m.group(1);
            boolean ok = false;
            for (String allow : ALLOWED_TABLES) {
                if (allow.equals(t)) {
                    ok = true;
                    break;
                }
            }
            if (!ok) {
                return "表不在白名单内: " + t;
            }
        }
        return null;
    }

    private static String ensureLimit(String sql, int limit) {
        String low = sql.toLowerCase(Locale.ROOT);
        if (low.contains(" limit ")) {
            return sql;
        }
        return sql + " LIMIT " + limit;
    }

    private List<Map<String, Object>> execute(String sql) {
        return jdbc.query(
                (Connection con) -> {
                    PreparedStatement ps = con.prepareStatement(sql);
                    ps.setQueryTimeout(5);
                    ps.setMaxRows(200);
                    return ps;
                },
                (ResultSet rs) -> {
                    List<Map<String, Object>> out = new ArrayList<>();
                    ResultSetMetaData md = rs.getMetaData();
                    int n = md.getColumnCount();
                    while (rs.next()) {
                        Map<String, Object> row = new LinkedHashMap<>();
                        for (int i = 1; i <= n; i++) {
                            row.put(md.getColumnLabel(i), rs.getObject(i));
                        }
                        out.add(row);
                    }
                    return out;
                });
    }
}
