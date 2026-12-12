package com.kawa.ai.web;

import com.kawa.ai.utils.R;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.util.Map;

@RestController
@RequestMapping("/ai/orchestration")
public class OrchestrationController {

    private final RestClient restClient;

    public OrchestrationController(
            RestClient.Builder builder,
            @Value("${trip.ai.langgraph.base-url:http://127.0.0.1:8090}") String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public R<Map<String, Object>> orchestrate(@RequestBody OrchestrationRequest request) {
        if (request.getQuestion() == null || request.getQuestion().isBlank()) {
            throw new IllegalArgumentException("问题不能为空");
        }
        String threadId = request.getThreadId() == null || request.getThreadId().isBlank()
                ? java.util.UUID.randomUUID().toString()
                : request.getThreadId();
        Map<String, Object> result = restClient.post()
                .uri("/orchestrate")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("question", request.getQuestion(), "thread_id", threadId))
                .retrieve()
                .body(Map.class);
        return R.ok(result);
    }

    public static class OrchestrationRequest {
        private String question;
        private String threadId;

        public String getQuestion() { return question; }
        public void setQuestion(String question) { this.question = question; }
        public String getThreadId() { return threadId; }
        public void setThreadId(String threadId) { this.threadId = threadId; }
    }
}
