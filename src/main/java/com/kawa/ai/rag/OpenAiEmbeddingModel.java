package com.kawa.ai.rag;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * OpenAI 兼容的 /embeddings 客户端。
 *
 * <p>可以把 base-url 指向本地 Ollama（http://127.0.0.1:11434/v1）或任意兼容网关，
 * 这样就把「哈希向量」换成真正的语义向量，其它代码不用改。
 */
@Slf4j
public class OpenAiEmbeddingModel implements EmbeddingModel {

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int dim;
    private final ObjectMapper mapper;

    public OpenAiEmbeddingModel(String baseUrl, String apiKey, String model, int dim, ObjectMapper mapper) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.dim = dim;
        this.mapper = mapper;
    }

    @Override
    public String name() {
        return "openai:" + model;
    }

    @Override
    public int dim() {
        return dim;
    }

    @Override
    public float[] embed(String text) {
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", model);
            body.put("input", text == null ? "" : text);
            String resp = post(baseUrl + "/embeddings", body.toString());
            JsonNode root = mapper.readTree(resp);
            JsonNode data = root.path("data");
            if (!data.isArray() || data.size() == 0) {
                throw new IllegalStateException("embedding 响应为空: " + resp);
            }
            ArrayNode arr = (ArrayNode) data.get(0).path("embedding");
            float[] v = new float[arr.size()];
            for (int i = 0; i < arr.size(); i++) {
                v[i] = (float) arr.get(i).asDouble();
            }
            return HashingEmbeddingModel.normalize(v);
        } catch (Exception e) {
            throw new IllegalStateException("调用 embedding 服务失败: " + e.getMessage(), e);
        }
    }

    private String post(String url, String json) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(10_000);
        conn.setReadTimeout(60_000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        if (apiKey != null && !apiKey.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        }
        try (OutputStream os = conn.getOutputStream()) {
            os.write(json.getBytes(StandardCharsets.UTF_8));
        }
        int code = conn.getResponseCode();
        InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String resp = read(is);
        if (code >= 400) {
            throw new IllegalStateException("HTTP " + code + " " + resp);
        }
        return resp;
    }

    private static String read(InputStream is) throws Exception {
        if (is == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }
}
