package com.kawa.ai.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.utils.R;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.Set;

/** Speech transcription for clients that configure an OpenAI-compatible audio service. */
@RestController
@RequestMapping("/ai/input")
public class InputController {
    private static final long MAX_AUDIO_BYTES = 10 * 1024 * 1024;
    private static final Set<String> AUDIO_TYPES = Set.of(
            "audio/webm", "video/webm", "audio/ogg", "audio/mp4", "video/mp4",
            "audio/mpeg", "audio/wav", "audio/x-wav", "audio/flac", "audio/x-m4a");
    private final AiProperties props;
    private final ObjectMapper mapper;
    private final RestTemplate client;
    private final com.kawa.ai.input.VisionInputService vision;

    public InputController(AiProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
        this.vision = new com.kawa.ai.input.VisionInputService(props, mapper);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(10_000);
        factory.setReadTimeout(90_000);
        this.client = new RestTemplate(factory);
    }

    @GetMapping("/capabilities")
    public R<Map<String, Object>> capabilities() {
        return R.ok(Map.of("serverSpeech", !props.getSpeech().getBaseUrl().isBlank(), "vision", vision.available()));
    }

    @PostMapping("/image")
    public ResponseEntity<R<com.kawa.ai.input.VisionInputService.Analysis>> image(
            @org.springframework.web.bind.annotation.RequestBody Map<String, String> request) {
        try {
            return ResponseEntity.ok(R.ok(vision.analyze(request.get("imageDataUrl"), request.get("message"))));
        } catch (org.springframework.web.server.ResponseStatusException exception) {
            return ResponseEntity.status(exception.getStatusCode()).body(R.error(exception.getStatusCode().value(), exception.getReason()));
        }
    }

    @PostMapping(value = "/transcribe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<R<Map<String, String>>> transcribe(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) return error(400, "录音为空，请重新录音");
        if (file.getSize() > MAX_AUDIO_BYTES) return error(413, "录音不能超过 10 MB");
        MediaType contentType;
        try {
            contentType = MediaType.parseMediaType(file.getContentType() == null ? "" : file.getContentType());
        } catch (IllegalArgumentException exception) {
            return error(415, "不支持的录音格式");
        }
        if (!AUDIO_TYPES.contains(contentType.getType() + "/" + contentType.getSubtype())) {
            return error(415, "不支持的录音格式");
        }
        AiProperties.Speech speech = props.getSpeech();
        if (speech.getBaseUrl().isBlank()) return error(503, "尚未配置服务端语音识别，请使用浏览器语音输入");
        URI endpoint;
        try {
            endpoint = URI.create(speech.getBaseUrl().replaceAll("/+$", "") + "/audio/transcriptions");
            if (!("http".equals(endpoint.getScheme()) || "https".equals(endpoint.getScheme())) || endpoint.getHost() == null) {
                return error(503, "语音识别服务地址配置有误");
            }
        } catch (IllegalArgumentException exception) {
            return error(503, "语音识别服务地址配置有误");
        }
        try {
            String filename = contentType.getSubtype().contains("mp4") || contentType.getSubtype().equals("x-m4a")
                    ? "recording.m4a" : "recording." + contentType.getSubtype().replace("x-", "");
            ByteArrayResource resource = new ByteArrayResource(file.getBytes()) {
                @Override
                public String getFilename() { return filename; }
            };
            HttpHeaders partHeaders = new HttpHeaders();
            partHeaders.setContentType(contentType);
            LinkedMultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
            parts.add("file", new HttpEntity<>(resource, partHeaders));
            parts.add("model", speech.getModel());
            parts.add("language", "zh");
            parts.add("response_format", "json");
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.MULTIPART_FORM_DATA);
            if (!speech.getApiKey().isBlank()) headers.setBearerAuth(speech.getApiKey());
            String body = client.postForObject(endpoint, new HttpEntity<>(parts, headers), String.class);
            JsonNode result = mapper.readTree(body == null ? "{}" : body);
            String text = result.path("text").asText("").trim();
            if (text.isEmpty()) return error(422, "没有识别到语音，请靠近麦克风重试");
            return ResponseEntity.ok(R.ok(Map.of("text", text)));
        } catch (HttpStatusCodeException exception) {
            if (exception.getStatusCode().value() == 401 || exception.getStatusCode().value() == 403) {
                return error(502, "语音识别服务鉴权失败，请检查 SPEECH_API_KEY");
            }
            if (exception.getStatusCode().value() == 429) return error(429, "语音识别服务繁忙或额度不足，请稍后重试");
            return error(502, "语音识别服务返回错误，请检查服务地址、模型和录音格式");
        } catch (RestClientException exception) {
            return error(502, "语音识别服务连接失败或超时，请稍后重试");
        } catch (IOException exception) {
            return error(502, "无法读取录音或识别结果，请重试");
        }
    }

    private ResponseEntity<R<Map<String, String>>> error(int status, String message) {
        return ResponseEntity.status(status).body(R.error(status, message));
    }
}
