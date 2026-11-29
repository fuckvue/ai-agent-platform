package com.kawa.ai.trip;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 调 trip_cloud_52 微服务（走网关 9999）。
 *
 * <p>写操作（发评论、审核）需要登录态：这里用测试账号自动登录拿 JWT，
 * 之后每次请求带 <code>token</code> 请求头。
 */
@Slf4j
@Component
public class TripApiClient {

    private final RestTemplate rest;
    private final RestTemplate writes;
    private final ObjectMapper mapper;
    private final String baseUrl;
    private final String username;
    private final String password;

    private volatile String token;

    public TripApiClient(AiProperties props, ObjectMapper mapper) {
        this.mapper = mapper;
        AiProperties.Trip t = props.getTrip();
        this.baseUrl = trimEnd(t.getBaseUrl());
        this.username = t.getUsername();
        this.password = t.getPassword();

        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(3000);
        f.setReadTimeout(15000);
        this.rest = new RestTemplate(f);
        SimpleClientHttpRequestFactory writeFactory = new SimpleClientHttpRequestFactory() {
            @Override
            protected void prepareConnection(java.net.HttpURLConnection connection, String method) throws java.io.IOException {
                super.prepareConnection(connection, method);
                connection.setInstanceFollowRedirects(false);
            }
        };
        writeFactory.setBufferRequestBody(false);
        writeFactory.setConnectTimeout(3000);
        writeFactory.setReadTimeout(15000);
        this.writes = new RestTemplate(writeFactory);
    }

    // ------------------------------------------------------------ 对外方法

    /** 查攻略：关键词命中标题/摘要/目的地，keyword 为空则按浏览量返回热门 */
    public List<Map<String, Object>> searchStrategies(String keyword, int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        String kw = keyword == null ? "" : keyword.trim().toLowerCase();

        // 1) 先按目的地名查（站内 findStrategyByDestName 能命中「广州」这类城市名）
        if (!kw.isEmpty()) {
            try {
                MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
                form.add("keyword", keyword.trim());
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
                ResponseEntity<String> resp = rest.exchange(baseUrl + "/article/strategies/findStrategyByDestName",
                        HttpMethod.POST, new HttpEntity<>(form, headers), String.class);
                JsonNode data = parseData(resp.getBody());
                if (data != null && data.isArray() && data.size() > 0) {
                    out.addAll(matchStrategies(data, kw, limit));
                }
            } catch (Exception e) {
                log.debug("按目的地查攻略失败: {}", e.getMessage());
            }
        }

        // 2) 没命中就退回热门列表 + 本地关键词过滤
        if (out.isEmpty()) {
            JsonNode data = get("/article/strategies/query", kv("pageNum", "1", "pageSize", "10", "orderBy", "viewnum"));
            JsonNode records = data == null ? null : data.path("records");
            if (records != null && records.isArray()) {
                out.addAll(matchStrategies(records, kw, limit));
            }
        }
        return out;
    }

    private List<Map<String, Object>> matchStrategies(JsonNode records, String kw, int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (JsonNode r : records) {
            String title = r.path("title").asText("");
            String summary = r.path("summary").asText("");
            String dest = r.path("destName").asText("");
            if (kw.isEmpty()
                    || title.toLowerCase().contains(kw)
                    || summary.toLowerCase().contains(kw)
                    || dest.toLowerCase().contains(kw)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", r.path("id").asLong());
                m.put("title", title);
                m.put("destName", dest);
                m.put("themeName", r.path("themeName").asText(""));
                m.put("viewnum", r.path("viewnum").asInt(0));
                m.put("summary", summary.length() > 120 ? summary.substring(0, 120) + "…" : summary);
                out.add(m);
            }
            if (out.size() >= limit) {
                break;
            }
        }
        return out;
    }


    /** 攻略详情 */
    public JsonNode strategyDetail(long id) {
        return get("/article/strategies/detail", kv("id", String.valueOf(id)));
    }

    /** 写游记（trip 侧已新增 POST /travels/save） */
    public JsonNode createTravel(Map<String, Object> body) {
        try {
            return exchangeRaw("/article/travels/save", mapper.writeValueAsString(body), true);
        } catch (Exception e) {
            log.warn("trip 写游记失败: {}", e.getMessage());
            return null;
        }
    }

    /** 写攻略评论 */
    public String commentStrategy(long strategyId, String content) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("strategyId", String.valueOf(strategyId));
        form.add("content", content);
        form.add("level", "1");
        form.add("city", "广州");
        form.add("headImgUrl", "/images/default.jpg");
        return postForm("/comment/strategies/comments/save", form);
    }

    /** 写游记评论 */
    public String commentTravel(long travelId, String content) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("travelId", String.valueOf(travelId));
        form.add("content", content);
        form.add("type", "1");
        form.add("level", "1");
        form.add("city", "广州");
        form.add("headImgUrl", "/images/default.jpg");
        return postForm("/comment/travels/comments/save", form);
    }

    // ------------------------------------------------------------ 用户管理（仅管理员）

    /** 管理员创建用户 */
    public String adminCreateUser(String phone, String nickname, String password, int level, String city) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("phone", phone);
        form.add("nickname", nickname);
        form.add("password", password);
        form.add("level", String.valueOf(level));
        form.add("city", city == null ? "深圳" : city);
        return postForm("/users/user/admin/create", form);
    }

    /** 管理员删除用户 */
    public String adminDeleteUser(long userId) {
        return postForm("/users/user/admin/delete/" + userId, new LinkedMultiValueMap<>());
    }

    /** 管理员查看用户列表 */
    public java.util.List<java.util.Map<String, Object>> adminListUsers(int limit) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("current", "1");
        form.add("size", String.valueOf(Math.max(1, limit)));
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        h.set("token", tokenForCall());
        try {
            ResponseEntity<String> resp = rest.exchange(baseUrl + "/users/user/admin/list", HttpMethod.POST,
                    new HttpEntity<>(form, h), String.class);
            JsonNode data = parseData(resp.getBody());
            java.util.List<java.util.Map<String, Object>> out = new ArrayList<>();
            if (data != null && data.isArray()) {
                for (JsonNode n : data) {
                    java.util.Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", n.path("id").asLong());
                    m.put("nickname", n.path("nickname").asText(""));
                    m.put("phone", n.path("phone").asText(""));
                    m.put("level", n.path("level").asInt(0));
                    out.add(m);
                }
            }
            return out;
        } catch (Exception e) {
            log.warn("查询用户列表失败: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    /** 游记详情（用来判断作者） */
    public com.fasterxml.jackson.databind.JsonNode travelDetail(long id) {
        return get("/article/travels/detail", kv("id", String.valueOf(id)));
    }

    /** 后台：删除游记 */
    public String deleteTravel(long id) {
        return postForm("/article/travels/delete/" + id, new LinkedMultiValueMap<>());
    }

    /** 后台：游记列表 */
    public List<Map<String, Object>> listTravels(int limit) {
        JsonNode data = get("/article/travels/list", kv());
        List<Map<String, Object>> out = new ArrayList<>();
        if (data == null || !data.isArray()) {
            return out;
        }
        for (JsonNode r : data) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.path("id").asLong());
            m.put("title", r.path("title").asText(""));
            m.put("authorId", r.path("authorId").asLong(0));
            m.put("destName", r.path("destName").asText(""));
            m.put("state", stateText(r.path("state").asInt(0)));
            m.put("viewnum", r.path("viewnum").asInt(0));
            m.put("createTime", r.path("createTime").asText(""));
            out.add(m);
            if (out.size() >= limit) {
                break;
            }
        }
        return out;
    }

    /** 后台：审核游记 state=2 通过 / 3 拒绝 */
    public String auditTravel(long id, int state) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("id", String.valueOf(id));
        form.add("state", String.valueOf(state));
        return postForm("/article/travels/audit", form);
    }

    // ------------------------------------------------------------ 登录

    /** 用账号密码换 trip 的 JWT（账号在校验 trip_user 表） */
    public java.util.Map<String, Object> login(String username, String password) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("username", username);
        form.add("password", password);
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        try {
            ResponseEntity<String> resp = rest.exchange(baseUrl + "/users/user/login", HttpMethod.POST,
                    new HttpEntity<>(form, h), String.class);
            JsonNode data = parseData(resp.getBody());
            if (data == null || !data.hasNonNull("token")) {
                return null;
            }
            java.util.Map<String, Object> out = new LinkedHashMap<>();
            out.put("token", data.get("token").asText());
            out.put("user", mapper.convertValue(data.path("user"), java.util.Map.class));
            return out;
        } catch (org.springframework.web.client.ResourceAccessException e) {
            // 连不上网关 / 服务没起：不能当成密码错误
            log.warn("trip 服务不可达 {}: {}", username, e.getMessage());
            throw new TripOfflineException("服务器离线", e);
        } catch (Exception e) {
            log.warn("trip 登录失败 {}: {}", username, e.getMessage());
            return null;
        }
    }

    /** 当前用户自己的 JWT；没登录时退回配置账号（服务端任务用） */
    private String tokenForCall() {
        com.kawa.ai.auth.AuthUser u = com.kawa.ai.auth.AuthContext.get();
        if (u != null && u.getTripToken() != null && !u.getTripToken().isEmpty()) {
            return u.getTripToken();
        }
        return ensureToken();
    }

    // ------------------------------------------------------------ HTTP 基础

    private JsonNode get(String path, Map<String, String> params) {
        StringBuilder url = new StringBuilder(baseUrl).append(path);
        if (!params.isEmpty()) {
            url.append('?');
            params.forEach((k, v) -> url.append(k).append('=').append(enc(v)).append('&'));
        }
        try {
            return exchange(url.toString(), null, false);
        } catch (Exception e) {
            log.warn("trip 查询失败 {} : {}", path, e.getMessage());
            return null;
        }
    }

    private String postForm(String path, MultiValueMap<String, String> form) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
            headers.set("token", tokenForCall());
            attachApprovalKey(headers);
            ResponseEntity<String> resp = writes.exchange(baseUrl + path, HttpMethod.POST,
                    new HttpEntity<>(form, headers), String.class);
            if (!approvalConfirmed(resp)) return "审批转发结果无法确认";
            JsonNode root = parseRoot(resp.getBody());
            if (root == null) {
                return "调用失败：trip 服务无响应";
            }
            int code = root.path("code").asInt(500);
            return code == 200 ? "成功" : "失败(" + code + ")：" + root.path("msg").asText("");
        } catch (Exception e) {
            return "调用异常：" + e.getMessage();
        }
    }

    private JsonNode exchangeRaw(String path, String json, boolean auth) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (auth) {
            headers.set("token", tokenForCall());
            attachApprovalKey(headers);
        }
        ResponseEntity<String> resp = writes.exchange(baseUrl + path, HttpMethod.POST,
                new HttpEntity<>(json, headers), String.class);
        if (!approvalConfirmed(resp)) return null;
        JsonNode root = parseRoot(resp.getBody());
        return root != null && root.path("code").asInt(500) == 200 && root.hasNonNull("data") ? root.get("data") : null;
    }

    private static boolean approvalConfirmed(ResponseEntity<?> response) {
        String key = com.kawa.ai.governance.ApprovalExecution.key();
        return key == null || key.equals(response.getHeaders().getFirst("X-Approval-Dispatch"));
    }

    private static void attachApprovalKey(HttpHeaders headers) {
        String key = com.kawa.ai.governance.ApprovalExecution.key();
        if (key != null) headers.set("Idempotency-Key", key);
    }

    private JsonNode exchange(String url, String jsonBody, boolean auth) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (auth) {
            headers.set("token", tokenForCall());
        }
        ResponseEntity<String> resp = rest.exchange(url, jsonBody == null ? HttpMethod.GET : HttpMethod.POST,
                new HttpEntity<>(jsonBody, headers), String.class);
        return parseData(resp.getBody());
    }

    private JsonNode parseRoot(String body) {
        if (body == null || body.isEmpty()) {
            return null;
        }
        try {
            return mapper.readTree(body);
        } catch (Exception e) {
            return null;
        }
    }

    private JsonNode parseData(String body) {
        JsonNode root = parseRoot(body);
        if (root == null) {
            return null;
        }
        return root.has("data") ? root.get("data") : root;
    }

    /** 拿 token，没有就登录一次 */
    private synchronized String ensureToken() {
        if (token != null && !token.isEmpty()) {
            return token;
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("username", username);
        form.add("password", password);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        try {
            ResponseEntity<String> resp = rest.exchange(baseUrl + "/users/user/login", HttpMethod.POST,
                    new HttpEntity<>(form, headers), String.class);
            JsonNode data = parseData(resp.getBody());
            if (data != null && data.hasNonNull("token")) {
                token = data.get("token").asText();
                log.info("trip 登录成功，账号 {}", username);
            }
        } catch (org.springframework.web.client.ResourceAccessException e) {
            // 连不上网关 / 服务没起：不能当成密码错误
            log.warn("trip 服务不可达 {}: {}", username, e.getMessage());
            throw new TripOfflineException("服务器离线", e);
        } catch (Exception e) {
            log.warn("trip 登录失败: {}", e.getMessage());
        }
        return token == null ? "" : token;
    }

    private static Map<String, String> kv(String... pairs) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            m.put(pairs[i], pairs[i + 1]);
        }
        return m;
    }

    private static String stateText(int s) {
        switch (s) {
            case 1: return "待审核";
            case 2: return "已发布";
            case 3: return "已拒绝";
            default: return "草稿";
        }
    }

    private static String trimEnd(String s) {
        if (s == null || s.isEmpty()) {
            return "http://127.0.0.1:9999";
        }
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    private static String enc(String v) {
        try {
            return java.net.URLEncoder.encode(v, "UTF-8");
        } catch (Exception e) {
            return v;
        }
    }
}
