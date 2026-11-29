package com.kawa.controller;

import com.kawa.entity.StrategyComment;
import com.kawa.entity.TravelComment;
import com.kawa.mapper.StrategyCommentRepository;
import com.kawa.mapper.TravelCommentRepository;
import com.kawa.utils.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运营端-评论管理：攻略评论 / 游记评论的列表与删除。
 *
 * <p>评论存在 MongoDB，这里直接按时间倒序分页查，返回体同时带
 * {@code records/total}（MyBatis-Plus 习惯）和 {@code totalElements/totalPages}（页面模板习惯）。
 */
@Slf4j
@RestController
@RequestMapping("/mgr/comments")
public class CommentAdminController {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private StrategyCommentRepository strategyCommentRepository;

    @Autowired
    private TravelCommentRepository travelCommentRepository;

    /** 网关地址：容器里是 http://trip-gateway:9999，本机是 http://127.0.0.1:9999 */
    @org.springframework.beans.factory.annotation.Value("${trip.api.gateway:http://trip-gateway:9999}")
    private String gateway;

    /** 攻略评论分页（所属攻略标题实时取自 article 服务） */
    @GetMapping("/strategy")
    public R<Map<String, Object>> strategyPage(@RequestParam(defaultValue = "1") Integer current,
                                               @RequestParam(defaultValue = "10") Integer size,
                                               @RequestParam(required = false) String keyword) {
        Map<String, Object> data = page(StrategyComment.class, current, size, keyword);
        enrich(data, "strategyId", "strategyTitle", "/article/strategies/titles");
        return R.ok(data);
    }

    /** 游记评论分页（所属游记标题实时取自 article 服务） */
    @GetMapping("/travel")
    public R<Map<String, Object>> travelPage(@RequestParam(defaultValue = "1") Integer current,
                                             @RequestParam(defaultValue = "10") Integer size,
                                             @RequestParam(required = false) String keyword) {
        Map<String, Object> data = page(TravelComment.class, current, size, keyword);
        enrich(data, "travelId", "travelTitle", "/article/travels/titles");
        return R.ok(data);
    }

    /**
     * 给列表补上「所属攻略/游记」的标题：批量查 article 服务，一次请求搞定。
     *
     * <p>只影响返回体，不改库——评论表里的标题字段可能是历史空值。
     */
    @SuppressWarnings("unchecked")
    private void enrich(Map<String, Object> data, String idField, String titleField, String path) {
        List<?> records = (List<?>) data.get("records");
        if (records == null || records.isEmpty()) {
            return;
        }
        java.util.Set<String> ids = new java.util.LinkedHashSet<>();
        for (Object r : records) {
            if (r instanceof Map) {
                Object id = ((Map<?, ?>) r).get(idField);
                if (id != null) {
                    ids.add(String.valueOf(id));
                }
            } else {
                Object esId = readField(r, idField);
                if (esId != null) {
                    ids.add(String.valueOf(esId));
                }
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        try {
            java.net.URL url = new java.net.URL(gateway + path + "?ids=" + String.join(",", ids));
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(1500);
            conn.setReadTimeout(2500);
            if (conn.getResponseCode() != 200) {
                return;
            }
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            try (java.io.InputStream in = conn.getInputStream()) {
                while ((n = in.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                }
            }
            String body = new String(bos.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            com.alibaba.fastjson2.JSONObject json = com.alibaba.fastjson2.JSON.parseObject(body);
            com.alibaba.fastjson2.JSONObject titles = json.getJSONObject("data");
            if (titles == null) {
                return;
            }
            for (Object r : records) {
                if (r instanceof Map) {
                    Map<String, Object> m = (Map<String, Object>) r;
                    Object id = m.get(idField);
                    if (id != null && titles.containsKey(String.valueOf(id))) {
                        m.put(titleField, titles.getString(String.valueOf(id)));
                    }
                } else {
                    // 实体对象：用反射塞进去
                    Object id = readField(r, idField);
                    if (id != null && titles.containsKey(String.valueOf(id))) {
                        writeField(r, titleField, titles.getString(String.valueOf(id)));
                    }
                }
            }
        } catch (Exception e) {
            log.warn("补标题失败 {}: {}", path, e.getMessage());
        }
    }

    private static Object readField(Object bean, String name) {
        try {
            java.lang.reflect.Field f = bean.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(bean);
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeField(Object bean, String name, Object value) {
        try {
            java.lang.reflect.Field f = bean.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(bean, value);
        } catch (Exception ignore) {
            // 字段不存在就算了
        }
    }

    /** 删除攻略评论 */
    @PostMapping("/strategy/delete/{id}")
    public R<Boolean> deleteStrategy(@PathVariable String id) {
        strategyCommentRepository.deleteById(id);
        return R.ok(true);
    }

    /** 删除游记评论 */
    @PostMapping("/travel/delete/{id}")
    public R<Boolean> deleteTravel(@PathVariable String id) {
        travelCommentRepository.deleteById(id);
        return R.ok(true);
    }

    private Map<String, Object> page(Class<?> clazz, Integer current, Integer size, String keyword) {
        int page = current == null || current < 1 ? 1 : current;
        int rows = size == null || size < 1 ? 10 : Math.min(size, 100);
        Query query = new Query();
        if (keyword != null && !keyword.trim().isEmpty()) {
            query.addCriteria(org.springframework.data.mongodb.core.query.Criteria
                    .where("content").regex(java.util.regex.Pattern.quote(keyword.trim())));
        }
        long total = mongoTemplate.count(query, clazz);
        query.with(Sort.by(Sort.Direction.DESC, "createTime"))
                .skip((long) (page - 1) * rows)
                .limit(rows);
        List<?> list = mongoTemplate.find(query, clazz);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("records", list);
        data.put("total", total);
        data.put("current", page);
        data.put("size", rows);
        data.put("totalElements", total);
        data.put("totalPages", (int) Math.ceil(total / (double) rows));
        return data;
    }
}
