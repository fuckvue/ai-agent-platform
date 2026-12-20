package com.kawa.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.auth.AuthStore;
import com.kawa.ai.auth.AuthUser;
import com.kawa.ai.governance.ApprovalExecution;
import com.kawa.ai.governance.ApprovalStore;
import com.kawa.ai.governance.ToolGovernor;
import com.kawa.ai.domain.DomainRuntime;
import com.kawa.ai.kb.KnowledgeBaseService;
import com.kawa.ai.rag.RagService;
import com.kawa.ai.tenant.TenantContext;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.ToolOutcome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"trip.ai.domain=doc", "trip.ai.agent.session-store=db", "trip.ai.llm.enabled=false"})
@AutoConfigureMockMvc
class TenantApprovalIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ApprovalStore approvals;
    @Autowired KnowledgeBaseService kb;
    @Autowired RagService rag;
    @Autowired com.kawa.ai.tool.ToolRegistry tools;
    @Autowired ObjectMapper mapper;
    @MockBean AuthStore users;
    @SpyBean ToolGovernor governor;
    private static final String A = "p0-alpha", B = "p0-beta";

    @BeforeEach void setUp() {
        for (String tenant : new String[]{A, B}) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM ai_tenant WHERE tenant_id=?", Integer.class, tenant) == 0) {
                jdbc.update("INSERT INTO ai_tenant(tenant_id,name,max_role,write_enabled) VALUES(?,?,'admin',TRUE)", tenant, tenant);
            }
        }
        register(A, 101);
        register(A, 102);
        register(B, 201);
        AgentTool tool = mock(AgentTool.class);
        when(tool.writeOperation()).thenReturn(true);
        when(tool.requiredRole()).thenReturn("operator");
        doReturn(Optional.of(tool)).when(governor).findToolForApproval("write_test");
    }

    @Autowired com.kawa.ai.governance.EvalRunSchemaInitializer evalRunSchemaInitializer;

    @Test void evaluationHistorySchemaIsCreatedWhenSqlInitializationIsDisabled() {
        jdbc.execute("DROP TABLE ai_eval_run");
        evalRunSchemaInitializer.afterPropertiesSet();
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES"
                + " WHERE LOWER(TABLE_NAME)='ai_eval_run'", Integer.class));
    }

    @Test void dashboardSummaryClampsWindowAndReturnsAllCenters() throws Exception {
        mvc.perform(get("/ai/dashboard/summary").param("hours", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.windowHours").value(168))
                .andExpect(jsonPath("$.data.tenant").value("default"))
                .andExpect(jsonPath("$.data.data.status").isNotEmpty())
                .andExpect(jsonPath("$.data.evaluation.status").isNotEmpty())
                .andExpect(jsonPath("$.data.security.status").isNotEmpty())
                .andExpect(jsonPath("$.data.runtime.uptimeMs").isNumber());
    }

    @AfterEach void clearContext() {
        TenantContext.clear();
        org.springframework.test.util.ReflectionTestUtils.setField(DomainRuntime.class, "current", "doc");
    }

    private void register(String tenant, long id) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM ai_tenant_member WHERE tenant_id=? AND user_id=?", Integer.class, tenant, id) == 0) {
            jdbc.update("INSERT INTO ai_tenant_member(tenant_id,user_id) VALUES(?,?)", tenant, id);
        }
        AuthUser user = AuthUser.builder().userId(id).role("admin").token("u" + id).build();
        when(users.get(user.getToken())).thenReturn(user);
        when(users.getByReference(AuthStore.digest(user.getToken()))).thenReturn(user);
    }

    @Test void toolStatsOnlyIncludeTheActiveTenant() throws Exception {
        jdbc.update("INSERT INTO ai_tool_stat(tenant_id, tool, ok, cost_ms, error, created_at) VALUES(?,?,FALSE,?, ?, CURRENT_TIMESTAMP)",
                A, "stats_alpha", 3, "alpha summary");
        jdbc.update("INSERT INTO ai_tool_stat(tenant_id, tool, ok, cost_ms, error, created_at) VALUES(?,?,FALSE,?, ?, CURRENT_TIMESTAMP)",
                B, "stats_beta", 8, "beta summary");
        try {
            mvc.perform(as(get("/ai/tool-stats"), A, 101)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.total").value(1))
                    .andExpect(jsonPath("$.data.byTool[0].tool").value("stats_alpha"))
                    .andExpect(jsonPath("$.data.recentFailures[0].error").value("alpha summary"));
            mvc.perform(as(get("/ai/tool-stats"), B, 201)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.total").value(1))
                    .andExpect(jsonPath("$.data.byTool[0].tool").value("stats_beta"))
                    .andExpect(jsonPath("$.data.recentFailures[0].error").value("beta summary"));
        } finally {
            jdbc.update("DELETE FROM ai_tool_stat WHERE tool IN (?, ?)", "stats_alpha", "stats_beta");
        }
    }

    @Test void privateDocumentsAreScopedAcrossHttpSearchToolsAndMcp() throws Exception {
        long a = addDocument(A, "alphaquartz", "Confidential alphaquartz research record for tenant alpha");
        long b = addDocument(B, "betagarnet", "Confidential betagarnet research record for tenant beta");
        mvc.perform(get("/ai/kb/list").header("X-Tenant-Id", A)).andExpect(status().isForbidden());
        mvc.perform(as(get("/ai/kb/list"), B, 101)).andExpect(status().isForbidden());
        mvc.perform(as(get("/ai/kb/list"), A, 101)).andExpect(jsonPath("$.data[0].id").value((int) a))
                .andExpect(jsonPath("$.data.length()").value(1));
        jdbc.update("INSERT INTO ai_kb_image(doc_id,name,page_no,size_bytes) VALUES(?,?,?,?)", a, "sample.png", 1, 7);
        long image = jdbc.queryForObject("SELECT id FROM ai_kb_image WHERE doc_id=?", Long.class, a);
        mvc.perform(as(get("/ai/kb/images/{id}", a), A, 101)).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(as(get("/ai/kb/images/{id}", a), B, 201)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(as(get("/ai/kb/image/{id}", image), B, 201)).andExpect(status().isNotFound());
        mvc.perform(as(delete("/ai/kb/delete/{id}", a), B, 201)).andExpect(jsonPath("$.data").value(false));
        mvc.perform(as(get("/ai/rag/search").param("q", "alphaquartz"), A, 101))
                .andExpect(jsonPath("$.data.hits[0].docId").value("kb:" + a));
        String foreignHits = mvc.perform(as(get("/ai/rag/search").param("q", "alphaquartz betagarnet"), B, 201))
                .andExpect(jsonPath("$.data.hits[0].docId").value("kb:" + b)).andReturn().getResponse().getContentAsString();
        assertFalse(foreignHits.contains("\"kb:" + a + "\""));
        mvc.perform(post("/ai/chat/stream").header("X-Tenant-Id", A).contentType("application/json")
                .content("{\"message\":\"alphaquartz\"}")).andExpect(status().isForbidden());
        MvcResult streamed = mvc.perform(as(post("/ai/chat/stream").contentType("application/json")
                .content("{\"sessionId\":\"p0-stream-beta\",\"message\":\"betagarnet\"}"), B, 201))
                .andExpect(request().asyncStarted()).andReturn();
        String events = mvc.perform(asyncDispatch(streamed)).andReturn().getResponse().getContentAsString();
        assertTrue(events.contains("/ai/?kb=" + b), events);
        assertFalse(events.contains("alphaquartz"), events);
        assertFalse(mcp(B, 201, "resources/list", "{}").toString().contains("kb://doc/" + a + "\""));
        assertEquals(-32602, mcp(B, 201, "resources/read", "{\"uri\":\"kb://doc/" + a + "\"}").at("/error/code").asInt());
        assertTrue(mcp(A, 101, "resources/read", "{\"uri\":\"kb://doc/" + a + "\"}").toString().contains("alphaquartz"));
        assertFalse(mcp(B, 201, "tools/call", "{\"name\":\"read_document\",\"arguments\":{\"docId\":" + a + "}}")
                .at("/result/content/0/text").asText().contains("alphaquartz"));
        String init = rpc("initialize", "{}");
        mvc.perform(as(post("/mcp").contentType("application/json").content(init), A, 201)).andExpect(status().isForbidden());
        MvcResult session = mvc.perform(as(post("/mcp").contentType("application/json").content(init), A, 101)).andReturn();
        mvc.perform(as(post("/mcp").header("Mcp-Session-Id", session.getResponse().getHeader("Mcp-Session-Id"))
                .contentType("application/json").content(rpc("resources/list", "{}")), B, 201)).andExpect(status().isNotFound());
        mvc.perform(as(delete("/ai/kb/delete/{id}", a), A, 101)).andExpect(jsonPath("$.data").value(true));
        mvc.perform(as(get("/ai/rag/search").param("q", "alphaquartz"), A, 101)).andExpect(jsonPath("$.data.total").value(0));
    }

    @Test void twoAdministratorsOnlySendOneWriteAndRetryReturnsRecordedResult() throws Exception {
        String id = approval("success", "{\"x\":1,\"y\":2}");
        assertEquals(id, approval("success", "{\"y\":2,\"x\":1}"));
        AtomicInteger writes = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        doAnswer(call -> {
            assertEquals(id, ApprovalExecution.key());
            writes.incrementAndGet();
            started.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("test timed out");
            return ToolOutcome.of(mapper.createObjectNode().put("text", "stored"));
        }).when(governor).executeDirect(eq("write_test"), any());
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<JsonNode> winner = pool.submit(() -> approve(A, 101, id));
            assertTrue(started.await(10, TimeUnit.SECONDS));
            assertEquals("EXECUTING", approve(A, 102, id).at("/data/state").asText());
            assertEquals(404, approve(B, 201, id).path("code").asInt());
            release.countDown();
            assertEquals("SUCCEEDED", winner.get(10, TimeUnit.SECONDS).at("/data/state").asText());
            assertEquals("stored", mapper.readTree(approve(A, 102, id).at("/data/result").asText()).path("text").asText());
            assertEquals(1, writes.get());
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test void uncertainWriteCannotBeReplayedOrRejectedAfterClaim() throws Exception {
        String id = approval("uncertain", "{}");
        doReturn(ToolOutcome.error("downstream timed out")).when(governor).executeDirect(eq("write_test"), any());
        assertEquals("UNKNOWN", approve(A, 101, id).at("/data/state").asText());
        assertEquals("UNKNOWN", approve(A, 102, id).at("/data/state").asText());
        assertEquals(id, approval("uncertain", "{}"));
        mvc.perform(as(post("/ai/approvals/{id}/reject", id), A, 102)).andExpect(jsonPath("$.code").value(409));
        verify(governor, times(1)).executeDirect(eq("write_test"), any());
    }

    @Test void uploadedDocumentsAreIndexedAndSearchableInOtaDomainWithoutCrossTenantResults() {
        org.springframework.test.util.ReflectionTestUtils.setField(DomainRuntime.class, "current", "ota");
        TenantContext.set(A);
        long id = -1;
        try {
            String text = "OTA integration probe quartzota. ".repeat(120);
            java.util.Map<String, Object> imported = kb.importText("ota-knowledge-probe.txt", text, null);
            id = ((Number) imported.get("id")).longValue();
            long indexedId = id;

            assertEquals(Boolean.TRUE, imported.get("indexed"));
            assertTrue(((Number) imported.get("chunkCount")).intValue() > 0);
            assertTrue(rag.search("quartzota", 5).stream()
                    .anyMatch(hit -> ("kb:" + indexedId).equals(hit.getChunk().getDocId())));

            TenantContext.set(B);
            assertTrue(rag.search("quartzota", 5).stream()
                    .noneMatch(hit -> ("kb:" + indexedId).equals(hit.getChunk().getDocId())));
        } finally {
            TenantContext.set(A);
            if (id > 0) kb.delete(id);
            TenantContext.clear();
            org.springframework.test.util.ReflectionTestUtils.setField(DomainRuntime.class, "current", "doc");
        }
    }

    @Test void legacyDocumentsRecoverTheirIndexAndToolsWorkInOta() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(DomainRuntime.class, "current", "ota");
        TenantContext.set(A);
        long id = -1;
        try {
            id = ((Number) kb.importText("游戏兑换资料.txt",
                    "港服罗德岛测试兑换码 quartzlegacy2026，可在游戏设置兑换。".repeat(30), null).get("id")).longValue();
            jdbc.update("DELETE FROM ai_rag_chunk WHERE doc_id=?", "kb:" + id);
            jdbc.update("UPDATE ai_kb_doc SET chunk_count=0 WHERE id=?", id);
            assertTrue(tools.find("list_documents").isPresent());
            assertTrue(tools.find("read_document").isPresent());
            assertTrue(tools.find("search_knowledge_base").isPresent());

            TenantContext.set(B);
            assertTrue(rag.searchUploadedDocuments("quartzlegacy2026", 5).isEmpty());
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ai_rag_chunk WHERE doc_id=?",
                    Integer.class, "kb:" + id));
            TenantContext.set(A);
            long documentId = id;
            assertTrue(kb.list().stream().anyMatch(doc -> ((Number) doc.get("id")).longValue() == documentId
                    && ((Number) doc.get("chunkCount")).intValue() > 0));
            assertFalse(rag.searchUploadedDocuments("quartzlegacy2026", 5).isEmpty());
            assertTrue(rag.searchUploadedDocuments("quartzlegacy2026", 5).stream()
                    .allMatch(hit -> hit.getChunk().getDocId().equals("kb:" + documentId)));
            assertTrue(tools.invoke("search_knowledge_base", mapper.readTree("{\"query\":\"quartzlegacy2026\"}"))
                    .getText().contains("quartzlegacy2026"));

            jdbc.update("UPDATE ai_rag_chunk SET embed_model='obsolete' WHERE doc_id=?", "kb:" + id);
            assertFalse(rag.searchUploadedDocuments("quartzlegacy2026", 5).isEmpty());
        } finally {
            TenantContext.set(A);
            if (id > 0) kb.delete(id);
        }
    }

    @Test void textUploadsDecodeChineseAndReturnDocumentCitationsInOta() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(DomainRuntime.class, "current", "ota");
        TenantContext.set(A);
        String content = "事前讚好活動獎勵序號，港服罗德岛兑换码 quartzencoding，奖励补血剂八个。";
        for (String encoding : new String[]{"UTF-8", "GB18030", "UTF-16"}) {
            long id = -1;
            try {
                var file = new org.springframework.mock.web.MockMultipartFile("file", "兑换码.txt", "text/plain",
                        content.getBytes(java.nio.charset.Charset.forName(encoding)));
                id = ((Number) kb.upload(file).get("id")).longValue();
                assertEquals(content, kb.read(id).get("content"));
                assertFalse(rag.searchUploadedDocuments("quartzencoding", 5).isEmpty());
                ToolOutcome outcome = tools.invoke("read_document", mapper.createObjectNode().put("docId", id));
                assertEquals(1, outcome.getCitations().size());
                assertEquals(id, outcome.getCitations().get(0).getSourceId());
            } finally {
                if (id > 0) kb.delete(id);
            }
        }
    }

    @Test void frontendNavigationResolvesToTheBuiltApplication() throws Exception {
        String expected = new org.springframework.core.io.ClassPathResource("static/ui/index.html").exists()
                ? "/ui/index.html" : "/ai/index.html";
        for (String path : new String[]{"/", "/ui", "/ui/"}) {
            mvc.perform(get(path)).andExpect(status().isOk()).andExpect(forwardedUrl(expected));
        }
    }

    private long addDocument(String tenant, String name, String text) {
        TenantContext.set(tenant);
        try { return ((Number) kb.importText(name, text, null).get("id")).longValue(); }
        finally { TenantContext.clear(); }
    }

    private String approval(String session, String args) {
        TenantContext.set(A);
        try { return approvals.create(session, "write_test", args, "admin", 101L, AuthStore.digest("u101")).getId(); }
        finally { TenantContext.clear(); }
    }

    private JsonNode approve(String tenant, int user, String id) throws Exception {
        return json(mvc.perform(as(post("/ai/approvals/{id}/approve", id), tenant, user)).andReturn());
    }

    private JsonNode mcp(String tenant, int user, String method, String params) throws Exception {
        return json(mvc.perform(as(post("/mcp").contentType("application/json").content(rpc(method, params)), tenant, user)).andReturn());
    }

    private static String rpc(String method, String params) {
        return "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + method + "\",\"params\":" + params + "}";
    }

    private JsonNode json(MvcResult result) throws Exception { return mapper.readTree(result.getResponse().getContentAsByteArray()); }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, String tenant, int user) {
        return request.header("X-Tenant-Id", tenant).header("X-Auth-Token", "u" + user);
    }
}
