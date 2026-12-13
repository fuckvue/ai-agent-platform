package com.kawa.ai.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RuleBasedChatModelTest {

    private RuleBasedChatModel model(String domain) {
        AiProperties props = new AiProperties();
        props.setDomain(domain);
        return new RuleBasedChatModel(new ObjectMapper(), props);
    }

    private List<LlmMessage> messages(String question) {
        return Arrays.asList(LlmMessage.system("你是助手"), LlmMessage.user(question));
    }

    @Test
    void faultCodeQuestionPlansFaultCodeTool() {
        LlmCompletion completion = model("ota").complete(messages("E1041 是什么故障？"), Collections.emptyList());
        assertTrue(completion.hasToolCalls());
        assertEquals("query_fault_code", completion.getToolCalls().get(0).getName());
    }

    @Test
    void vinQuestionPlansVehicleTool() {
        LlmCompletion completion = model("ota")
                .complete(messages("LDC613P23R1000002 现在什么情况"), Collections.emptyList());
        assertTrue(completion.hasToolCalls());
        assertEquals("get_vehicle_info", completion.getToolCalls().get(0).getName());
    }

    @Test
    void otaCanListAndSearchUploadedDocuments() {
        assertEquals("list_documents", model("ota")
                .complete(messages("我刚才导入了一个文档"), Collections.emptyList()).getToolCalls().get(0).getName());
        assertEquals("search_knowledge_base", model("ota")
                .complete(messages("港服罗德岛兑换码"), Collections.emptyList()).getToolCalls().get(0).getName());
    }

    @Test
    void docDomainFallsBackToKnowledgeSearch() {
        LlmCompletion completion = model("doc")
                .complete(messages("HashMap 的扩容机制"), Collections.emptyList());
        assertTrue(completion.hasToolCalls());
        assertEquals("search_knowledge_base", completion.getToolCalls().get(0).getName());
    }
}
