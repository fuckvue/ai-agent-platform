package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.config.AiProperties;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class ToolRegistryTest {

    private static AgentTool fake(String name, String domain) {
        return new AgentTool() {
            @Override
            public String domain() {
                return domain;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public String description() {
                return "测试工具";
            }

            @Override
            public ObjectNode inputSchema() {
                return Schemas.schema();
            }

            @Override
            public ToolOutcome invoke(JsonNode args) {
                return ToolOutcome.of(Json.MAPPER.createObjectNode());
            }
        };
    }

    @Test
    void onlyCurrentDomainAndWildcardToolsAreRegistered() {
        AiProperties props = new AiProperties();
        props.setDomain("ota");
        new com.kawa.ai.domain.DomainRuntime(props);
        ToolRegistry registry = new ToolRegistry(Arrays.asList(
                fake("ota_tool", "ota"),
                fake("travel_tool", "travel"),
                fake("web_tool", "*")), new com.kawa.ai.governance.ToolMetrics(new org.springframework.jdbc.core.JdbcTemplate()));

        List<String> names = registry.all().stream()
                .map(AgentTool::name).collect(Collectors.toList());

        assertTrue(names.contains("ota_tool"));
        assertTrue(names.contains("web_tool"), "通配域工具应在所有领域可用");
        assertFalse(names.contains("travel_tool"));
        assertEquals(2, registry.specs().size());
    }

    @Test
    void unknownToolReturnsErrorInsteadOfThrowing() {
        AiProperties props = new AiProperties();
        props.setDomain("doc");
        new com.kawa.ai.domain.DomainRuntime(props);
        ToolRegistry registry = new ToolRegistry(Arrays.asList(fake("doc_tool", "doc")), new com.kawa.ai.governance.ToolMetrics(new org.springframework.jdbc.core.JdbcTemplate()));

        ToolOutcome outcome = registry.invoke("not_exists", Json.MAPPER.createObjectNode());
        assertTrue(outcome.isError());
    }
}
