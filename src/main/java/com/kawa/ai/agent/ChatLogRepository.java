package com.kawa.ai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.tool.Citation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import com.kawa.ai.tenant.TenantContext;

import java.sql.Timestamp;
import java.util.List;

/**
 * 对话日志落库，方便事后回看 Agent 到底调了什么工具、答了什么
 */
@Slf4j
@Repository
public class ChatLogRepository {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final boolean enabled;

    public ChatLogRepository(JdbcTemplate jdbc, ObjectMapper mapper, AiProperties props) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.enabled = props.getAgent().isLogChat();
    }

    public void save(String sessionId, String question, String answer, List<ToolInvocation> trace,
                     List<Citation> citations, String model, long costMs) {
        if (!enabled) {
            return;
        }
        try {
            jdbc.update("INSERT INTO ai_chat_log(tenant_id,session_id,question,answer,tool_trace,citations,model,cost_ms,created_at)"
                            + " VALUES(?,?,?,?,?,?,?,?,?)",
                    TenantContext.get(), sessionId, question, answer,
                    trace == null ? null : mapper.writeValueAsString(trace),
                    citations == null ? null : mapper.writeValueAsString(citations),
                    model, costMs, new Timestamp(System.currentTimeMillis()));
        } catch (Exception e) {
            log.warn("写对话日志失败: {}", e.getMessage());
        }
    }
}
