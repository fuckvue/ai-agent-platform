package com.kawa.ai.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.agent.AgentAnswer;
import com.kawa.ai.agent.AgentStreamListener;
import com.kawa.ai.agent.AiAgent;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.input.VisionInputService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ImageChatControllerTest {
    private final AiAgent agent = mock(AiAgent.class);
    private final VisionInputService vision = mock(VisionInputService.class);
    private final ChatController controller = new ChatController(agent, null, null, null, null,
            new AiProperties(), null, new ObjectMapper(), null, null, vision);

    @Test
    void imageOnlyRequestRunsAnalysisAndExistingAgent() {
        try {
            ChatRequest request = new ChatRequest();
            request.setSessionId("image-session");
            request.setImageDataUrl("test-image");
            when(vision.questionWithImage(null, "test-image")).thenReturn("图片关键词 桂林");
            when(agent.chat("image-session", "图片关键词 桂林", false, null)).thenReturn(AgentAnswer.builder().answer("桂林攻略").build());
            assertEquals("桂林攻略", controller.chat(request).getData().getAnswer());
            verify(agent).chat("image-session", "图片关键词 桂林", false, null);
        } finally { controller.shutdown(); }
    }

    @Test
    void imageOnlyStreamingRequestContinuesThroughAgent() throws Exception {
        try {
            when(vision.available()).thenReturn(true);
            when(vision.questionWithImage(null, "test-image")).thenReturn("图片关键词 桂林");
            doAnswer(invocation -> {
                AgentStreamListener listener = invocation.getArgument(4);
                listener.onDone(AgentAnswer.builder().answer("桂林攻略").build());
                return null;
            }).when(agent).chatStream(eq("image-session"), eq("图片关键词 桂林"), eq(true), isNull(), any(AgentStreamListener.class));
            MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
            MvcResult result = mvc.perform(post("/ai/chat/stream").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"sessionId\":\"image-session\",\"imageDataUrl\":\"test-image\",\"webSearch\":true}"))
                    .andExpect(request().asyncStarted()).andReturn();
            result.getAsyncResult(5000);
            mvc.perform(asyncDispatch(result)).andExpect(status().isOk())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("event:done")));
            verify(agent).chatStream(eq("image-session"), eq("图片关键词 桂林"), eq(true), isNull(), any(AgentStreamListener.class));
        } finally { controller.shutdown(); }
    }

    @Test
    void failedImageAnalysisDoesNotCallAgent() {
        try {
            ChatRequest request = new ChatRequest();
            request.setImageDataUrl("invalid-image");
            when(vision.questionWithImage(null, "invalid-image"))
                    .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片格式无效"));
            assertEquals(400, controller.chat(request).getCode());
            verifyNoInteractions(agent);
        } finally { controller.shutdown(); }
    }
}
