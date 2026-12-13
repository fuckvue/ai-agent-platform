package com.kawa.ai.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class InputControllerTest {
    private final AiProperties props = new AiProperties();
    private final InputController controller = new InputController(props, new ObjectMapper());
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

    @Test
    void reportsWhetherServerSpeechIsConfigured() throws Exception {
        mvc.perform(get("/ai/input/capabilities")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.serverSpeech").value(false));
        props.getSpeech().setBaseUrl("http://speech.test/v1");
        mvc.perform(get("/ai/input/capabilities")).andExpect(jsonPath("$.data.serverSpeech").value(true));
    }

    @Test
    void validatesAudioAndConfiguration() throws Exception {
        mvc.perform(multipart("/ai/input/transcribe").file(audio(new byte[0])))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/ai/input/transcribe")
                .file(new MockMultipartFile("file", "image.png", "image/png", new byte[]{1})))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(multipart("/ai/input/transcribe").file(audio(new byte[10 * 1024 * 1024 + 1])))
                .andExpect(status().isPayloadTooLarge());
        mvc.perform(multipart("/ai/input/transcribe").file(audio(new byte[]{1})))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void forwardsAudioAndReturnsRecognizedText() throws Exception {
        props.getSpeech().setBaseUrl("http://speech.test/v1/");
        props.getSpeech().setApiKey("test-key");
        RestTemplate client = (RestTemplate) ReflectionTestUtils.getField(controller, "client");
        MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();
        server.expect(requestTo("http://speech.test/v1/audio/transcriptions"))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(content().string(containsString("recording.webm")))
                .andExpect(content().string(containsString("whisper-1")))
                .andRespond(withSuccess("{\"text\":\"帮我查询广州旅游攻略\"}", MediaType.APPLICATION_JSON));
        mvc.perform(multipart("/ai/input/transcribe").file(audio(new byte[]{1, 2, 3})))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.text").value("帮我查询广州旅游攻略"));
        server.verify();
    }

    @Test
    void handlesProviderAuthenticationFailure() throws Exception {
        props.getSpeech().setBaseUrl("http://speech.test/v1");
        RestTemplate client = (RestTemplate) ReflectionTestUtils.getField(controller, "client");
        MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();
        server.expect(requestTo("http://speech.test/v1/audio/transcriptions"))
                .andRespond(withUnauthorizedRequest().body("provider-private-details"));
        mvc.perform(multipart("/ai/input/transcribe").file(audio(new byte[]{1})))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.msg").value("语音识别服务鉴权失败，请检查 SPEECH_API_KEY"));
        server.verify();
    }

    @Test
    void imageEndpointValidatesPayloadAndReportsConfiguration() throws Exception {
        mvc.perform(post("/ai/input/image").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.msg").value("请先添加图片"));
        mvc.perform(post("/ai/input/image").contentType(MediaType.APPLICATION_JSON)
                .content("{\"imageDataUrl\":\"data:image/png;base64,invalid\"}"))
                .andExpect(status().isBadRequest());
    }

    private MockMultipartFile audio(byte[] bytes) {
        return new MockMultipartFile("file", "recording.webm", "audio/webm;codecs=opus", bytes);
    }
}
