package com.kawa.ai.web;

import com.kawa.ai.rag.Hit;
import com.kawa.ai.rag.RagService;
import com.kawa.ai.utils.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RAG 管理接口：检索、重建索引、查看状态
 */
@Slf4j
@RestController
@RequestMapping("/ai/rag")
public class RagController {

    private final RagService ragService;

    private final com.kawa.ai.tenant.TenantPolicy tenantPolicy;

    public RagController(RagService ragService, com.kawa.ai.tenant.TenantPolicy tenantPolicy) {
        this.tenantPolicy = tenantPolicy;
        this.ragService = ragService;
    }

    /**
     * 直接体验检索效果（不经过大模型）
     * <pre>curl "http://127.0.0.1:8060/ai/rag/search?q=广州长隆亲子游&topK=3"</pre>
     */
    @GetMapping("/search")
    public R<Map<String, Object>> search(@RequestParam("q") String query,
                                        @RequestParam(value = "topK", defaultValue = "5") int topK) {
        if (query == null || query.trim().isEmpty()) {
            return R.error(R.CODE_ERROR_PARAM, "q 不能为空");
        }
        List<Hit> hits = ragService.search(query, topK);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Hit h : hits) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("docType", h.getChunk().getDocType());
            m.put("docId", h.getChunk().getDocId());
            m.put("title", h.getChunk().getTitle());
            m.put("destName", h.getChunk().getDestName());
            m.put("url", h.getChunk().getUrl());
            m.put("snippet", h.getSnippet());
            m.put("score", h.getScore());
            m.put("vectorScore", h.getVectorScore());
            m.put("lexicalScore", h.getLexicalScore());
            m.put("matchedBy", h.getMatchedBy());
            list.add(m);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("query", query);
        result.put("total", list.size());
        result.put("hits", list);
        return R.ok(result);
    }

    /** 全量重建知识库索引（新增攻略后调用一次即可） */
    @PostMapping("/rebuild")
    public R<Map<String, Object>> rebuild() {
        if (!tenantPolicy.writeAllowed(com.kawa.ai.tenant.TenantContext.get())) return R.error(403, "当前租户不允许重建索引");
        return R.ok(ragService.rebuild());
    }

    /** 索引状态 */
    @GetMapping("/stats")
    public R<Map<String, Object>> stats() {
        return R.ok(ragService.stats());
    }
}
