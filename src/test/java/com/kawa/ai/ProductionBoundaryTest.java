package com.kawa.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.auth.AuthContext;
import com.kawa.ai.auth.AuthUser;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.mcp.McpServer;
import com.kawa.ai.tenant.TenantPolicy;
import com.kawa.ai.tenant.TenantRepository;
import com.kawa.ai.tool.AgentTool;
import com.kawa.ai.tool.ToolRegistry;
import com.kawa.ai.web.ChatController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.Arrays;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProductionBoundaryTest {
    @AfterEach void clearIdentity() { AuthContext.clear(); }

    @Test void chatUsesServerIdentityTenantCapAndDemoRestriction() {
        TenantRepository repo = mock(TenantRepository.class);
        when(repo.maxRole(anyString())).thenReturn("operator");
        TenantPolicy policy = new TenantPolicy(repo);
        assertEquals("viewer", policy.chatRole(false));
        AuthContext.set(AuthUser.builder().role("admin").build());
        assertEquals("operator", policy.chatRole(false));
        assertEquals("viewer", policy.chatRole(true));
    }

    @Test void legacyDomainPostCannotChangeRunningInstance() throws Exception {
        ChatController c = new ChatController(null,null,null,null,null,null,null,null,null,null,null);
        try {
            MockMvcBuilders.standaloneSetup(c).build().perform(post("/ai/domain").param("value", "doc"))
                    .andExpect(status().isConflict());
        } finally { c.shutdown(); }
    }

    @Test void mcpListingAndInvocationBothRejectNonPublicTools() {
        ObjectMapper mapper = new ObjectMapper();
        ToolRegistry registry = mock(ToolRegistry.class);
        AgentTool denied = mock(AgentTool.class), read = mock(AgentTool.class);
        when(denied.name()).thenReturn("trigger_ota_upgrade");
        when(read.name()).thenReturn("query_fault_code");
        when(read.requiredRole()).thenReturn("viewer");
        when(registry.all()).thenReturn(Arrays.asList(read, denied));
        when(registry.find(denied.name())).thenReturn(Optional.of(denied));
        McpServer server = new McpServer(mapper, registry, null, new AiProperties());
        ObjectNode req = mapper.createObjectNode().put("id", 1).put("method", "tools/list");
        assertEquals(1, server.handle(req).at("/result/tools").size());
        assertEquals(read.name(), server.handle(req).at("/result/tools/0/name").asText());
        req.put("method", "tools/call").putObject("params").put("name", denied.name());
        assertEquals(-32602, server.handle(req).at("/error/code").asInt());
        verify(registry, never()).invoke(anyString(), any());
    }
}
