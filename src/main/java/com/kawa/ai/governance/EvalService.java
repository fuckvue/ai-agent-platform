package com.kawa.ai.governance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.agent.AiAgent;
import com.kawa.ai.agent.AgentAnswer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.kawa.ai.domain.DomainRuntime;
import com.kawa.ai.tenant.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 评测：拿 golden set 跑一遍，算关键词命中率、工具命中率、平均延迟。
 *
 * <p>改 prompt、换模型、调 topK 之后跑一次，就知道是变好还是变差。
 */
@Slf4j
@Service
public class EvalService {

    private final AiAgent agent;
    private final ObjectMapper mapper;
    private final JdbcTemplate jdbc;

    public EvalService(AiAgent agent, ObjectMapper mapper, JdbcTemplate jdbc) {
        this.agent = agent;
        this.mapper = mapper;
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> loadGolden() {
        List<Map<String, Object>> cases = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new ClassPathResource("eval/golden-set.jsonl").getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                JsonNode n = mapper.readTree(line);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("q", n.path("q").asText());
                m.put("keyword", n.path("keyword").asText(""));
                m.put("tool", n.path("tool").asText(""));
                cases.add(m);
            }
        } catch (Exception e) {
            log.warn("读取评测集失败: {}", e.getMessage());
        }
        return cases;
    }

    /** 跑评测，limit <= 0 表示全跑 */
    public Map<String, Object> run(int limit) {
        List<Map<String, Object>> cases = loadGolden();
        if (limit > 0 && cases.size() > limit) {
            cases = cases.subList(0, limit);
        }
        List<Map<String, Object>> details = new ArrayList<>();
        int keywordHit = 0;
        int toolHit = 0;
        long totalMs = 0;

        for (Map<String, Object> c : cases) {
            String q = String.valueOf(c.get("q"));
            String keyword = String.valueOf(c.get("keyword"));
            String expectTool = String.valueOf(c.get("tool"));
            long t0 = System.currentTimeMillis();
            AgentAnswer ans;
            try {
                ans = agent.chat("eval-" + UUID.randomUUID(), q);
            } catch (Exception e) {
                ans = null;
            }
            long cost = System.currentTimeMillis() - t0;
            totalMs += cost;

            String answer = ans == null ? "" : ans.getAnswer();
            boolean kw = !keyword.isEmpty() && answer != null && answer.contains(keyword);
            boolean th = false;
            if (ans != null && ans.getToolCalls() != null && !expectTool.isEmpty()) {
                th = ans.getToolCalls().stream().anyMatch(tc -> expectTool.equals(tc.getName()));
            }
            if (kw) {
                keywordHit++;
            }
            if (th) {
                toolHit++;
            }
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("question", q);
            d.put("keyword", keyword);
            d.put("keywordHit", kw);
            d.put("expectTool", expectTool);
            d.put("toolHit", th);
            d.put("costMs", cost);
            d.put("answerPreview", answer == null ? "" : answer.substring(0, Math.min(80, answer.length())));
            details.add(d);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        int n = cases.size();
        summary.put("total", n);
        summary.put("keywordHit", keywordHit);
        summary.put("keywordRate", n == 0 ? 0 : round(keywordHit * 100.0 / n));
        summary.put("toolHit", toolHit);
        summary.put("toolRate", n == 0 ? 0 : round(toolHit * 100.0 / n));
        summary.put("avgCostMs", n == 0 ? 0 : totalMs / n);
        summary.put("details", details);
        summary.put("finishedAt", System.currentTimeMillis());
        try {
            jdbc.update("INSERT INTO ai_eval_run(id,tenant_id,domain,finished_at,result_json) VALUES(?,?,?,?,?)",
                    UUID.randomUUID().toString(), TenantContext.get(), DomainRuntime.get(),
                    summary.get("finishedAt"), mapper.writeValueAsString(summary));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("评测结果序列化失败", e);
        }
        return summary;
    }

    public Map<String, Object> lastRun() {
        List<Map<String, Object>> runs = history(1);
        return runs.isEmpty() ? Map.of() : runs.get(0);
    }

    /** 当前租户、当前领域的最近评测，按完成时间倒序。 */
    public List<Map<String, Object>> history(int limit) {
        return jdbc.query("SELECT result_json FROM ai_eval_run WHERE tenant_id=? AND domain=?"
                        + " ORDER BY finished_at DESC,id DESC LIMIT ?",
                (rs, row) -> {
                    try {
                        return mapper.readValue(rs.getString(1),
                                new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
                    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                        throw new IllegalStateException("评测历史读取失败", e);
                    }
                }, TenantContext.get(), DomainRuntime.get(), Math.max(1, Math.min(limit, 20)));
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
