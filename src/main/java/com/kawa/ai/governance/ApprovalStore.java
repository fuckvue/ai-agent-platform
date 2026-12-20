package com.kawa.ai.governance;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.tenant.TenantContext;
import lombok.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;

/** Database ledger; terminal rows and unconfirmed claims are never replayed. */
@Component
public class ApprovalStore {
    public enum State { PENDING, EXECUTING, SUCCEEDED, UNKNOWN, REJECTED }

    @Value
    public static class Pending {
        String id;
        String sessionId;
        String tool;
        String args;
        String role;
        long createdAt;
        Long actorId;
        String actorSessionRef;
        State state;
        String result;
    }

    private static final String SELECT = "SELECT * FROM ai_approval_execution WHERE tenant_id=?";
    private static final RowMapper<Pending> ROW = ApprovalStore::row;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public ApprovalStore(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public Pending create(String sessionId, String tool, String args, String role, Long actorId, String actorSessionRef) {
        String tenant = TenantContext.get();
        String hash = intentHash(sessionId, tool, args, actorId);
        String id = UUID.randomUUID().toString();
        try {
            jdbc.update("INSERT INTO ai_approval_execution(tenant_id,id,intent_hash,session_id,tool,args,actor_role,actor_id,actor_session_ref,state,created_at,updated_at)"
                            + " VALUES(?,?,?,?,?,?,?,?,?,'PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                    tenant, id, hash, sessionId, tool, args, role, actorId, actorSessionRef);
        } catch (DuplicateKeyException ignored) {
            // Concurrent identical requests reuse the existing row, including a terminal one.
        }
        jdbc.update("UPDATE ai_approval_execution SET actor_session_ref=? WHERE tenant_id=? AND intent_hash=? AND state='PENDING'",
                actorSessionRef, tenant, hash);
        return jdbc.queryForObject(SELECT + " AND intent_hash=?", ROW, tenant, hash);
    }

    public List<Pending> list() {
        return jdbc.query(SELECT + " AND state IN ('PENDING','EXECUTING','UNKNOWN') ORDER BY created_at DESC LIMIT 200",
                ROW, TenantContext.get());
    }

    /** 全量审批状态计数，供中台使用，避免列表分页影响数量。 */
    public java.util.Map<String, Object> stats() {
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        for (State state : State.values()) {
            Long count = jdbc.queryForObject("SELECT COUNT(*) FROM ai_approval_execution WHERE tenant_id=? AND state=?",
                    Long.class, TenantContext.get(), state.name());
            result.put(state.name(), count == null ? 0L : count);
        }
        return result;
    }

    public Pending get(String id) {
        List<Pending> rows = jdbc.query(SELECT + " AND id=?", ROW, TenantContext.get(), id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Commit the exclusive claim before doing external work; no lease can cause a replay. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(String id, Long approverId) {
        return jdbc.update("UPDATE ai_approval_execution SET state='EXECUTING', approver_id=?, updated_at=CURRENT_TIMESTAMP"
                        + " WHERE tenant_id=? AND id=? AND state='PENDING'",
                approverId, TenantContext.get(), id) == 1;
    }

    public boolean reject(String id, Long approverId) {
        return jdbc.update("UPDATE ai_approval_execution SET state='REJECTED', approver_id=?, actor_session_ref=NULL, updated_at=CURRENT_TIMESTAMP"
                        + " WHERE tenant_id=? AND id=? AND state='PENDING'",
                approverId, TenantContext.get(), id) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(String id, boolean success, String result) {
        if (jdbc.update("UPDATE ai_approval_execution SET state=?, result=?, actor_session_ref=NULL, updated_at=CURRENT_TIMESTAMP"
                        + " WHERE tenant_id=? AND id=? AND state='EXECUTING'",
                success ? "SUCCEEDED" : "UNKNOWN", result, TenantContext.get(), id) != 1) {
            throw new IllegalStateException("审批结果状态更新失败");
        }
    }

    private String intentHash(String session, String tool, String args, Long actor) {
        try {
            ArrayNode key = mapper.createArrayNode().add(session).add(tool).add(actor);
            key.add(canonical(mapper.readTree(args)));
            return com.kawa.ai.auth.AuthStore.digest(key.toString());
        } catch (Exception e) {
            throw new IllegalArgumentException("审批参数无效", e);
        }
    }

    private JsonNode canonical(JsonNode node) {
        if (node.isObject()) {
            TreeSet<String> names = new TreeSet<>();
            node.fieldNames().forEachRemaining(names::add);
            ObjectNode object = mapper.createObjectNode();
            names.forEach(name -> object.set(name, canonical(node.get(name))));
            return object;
        }
        if (node.isArray()) {
            ArrayNode array = mapper.createArrayNode();
            node.forEach(item -> array.add(canonical(item)));
            return array;
        }
        return node;
    }

    private static Pending row(ResultSet rs, int ignored) throws SQLException {
        long actorId = rs.getLong("actor_id");
        Long actor = rs.wasNull() ? null : actorId;
        return new Pending(rs.getString("id"), rs.getString("session_id"), rs.getString("tool"),
                rs.getString("args"), rs.getString("actor_role"), rs.getTimestamp("created_at").getTime(),
                actor, rs.getString("actor_session_ref"), State.valueOf(rs.getString("state")), rs.getString("result"));
    }
}
