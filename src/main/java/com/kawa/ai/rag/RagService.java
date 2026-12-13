package com.kawa.ai.rag;

import com.kawa.ai.domain.DomainRuntime;
import com.kawa.ai.tenant.TenantContext;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kawa.ai.config.AiProperties;
import com.kawa.ai.rag.source.RagSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * RAG 核心服务：建索引 / 落库 / 加载 / 混合检索。
 *
 * <pre>
 *   业务库(攻略、游记)  ──清洗──▶ 切块 ──向量化──▶ ai_rag_chunk
 *                                                     │
 *   用户问题 ──向量化──────────────────────────────────┼──▶ 余弦 + BM25 融合 ──▶ TopK
 * </pre>
 */
@Slf4j
@Service
public class RagService {

    private final JdbcTemplate jdbc;
    private final AiProperties props;
    private final EmbeddingModel embedder;
    private final ObjectMapper mapper;
    /** 各领域语料源（攻略 / 游记 / OTA 文档） */
    private final List<RagSource> sources;
    private final TransactionTemplate transactions;

    /** 内存快照，重建时整体替换，检索无锁 */
    private static final class Snapshot {
        final List<Chunk> chunks;
        final Bm25Index bm25;
        Snapshot(List<Chunk> chunks, List<String> texts) {
            this.chunks = chunks;
            this.bm25 = new Bm25Index(texts);
        }
    }
    private volatile Snapshot snapshot = new Snapshot(Collections.emptyList(), Collections.emptyList());
    private final AtomicReference<Map<String, Object>> lastBuildRef = new AtomicReference<>(new HashMap<>());

    public RagService(JdbcTemplate jdbc, AiProperties props, EmbeddingModel embedder, ObjectMapper mapper,
                      List<RagSource> sources, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.props = props;
        this.embedder = embedder;
        this.mapper = mapper;
        this.sources = sources;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    private String s() {
        String v = props.getSource().getSchema();
        return v == null || !v.matches("[A-Za-z0-9_]+") ? "trip_article" : v;
    }

    /**
     * 索引标识 = 向量模型 + 领域。
     *
     * <p>旅游和 OTA 两套语料共用同一张切块表，带上领域后切换 profile 会自动重建索引，
     * 不会出现「OTA 服务加载了旅游切块」这种串味问题。
     */
    private String indexKey() {
        String d = DomainRuntime.get() == null ? "travel" : DomainRuntime.get().trim();
        return embedder.name() + "@" + d;
    }

    private String uploadedDocumentIndexKey() {
        return embedder.name() + "@uploaded-documents";
    }

    // ------------------------------------------------------------------ 建索引

    /**
     * 全量重建索引：清空 -> 读业务库 -> 切块 -> 向量化 -> 批量写入 -> 重新加载内存
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rebuild() {
        long begin = System.currentTimeMillis();
        boolean documents = documentDomain();
        if (documents) {
            jdbc.queryForObject("SELECT tenant_id FROM ai_tenant WHERE tenant_id=? FOR UPDATE", String.class, TenantContext.get());
        }
        return rebuildIndex(loadDocs(), documents, begin);
    }

    /** 为当前租户的上传文档单独建索引，不触碰当前领域的原生语料或其他租户。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> rebuildUploadedDocuments() {
        String tenantId = TenantContext.get();
        jdbc.queryForObject("SELECT tenant_id FROM ai_tenant WHERE tenant_id=? FOR UPDATE", String.class, tenantId);
        RagSource uploadedSource = sources.stream()
                .filter(source -> "uploaded-doc".equals(source.name()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("未注册上传文档知识库"));
        return rebuildIndex(uploadedSource.load(), true, System.currentTimeMillis());
    }

    /** 在当前租户的请求中恢复旧文档或向量模型切换后缺失的索引。 */
    public void ensureUploadedDocumentIndex() {
        if (!uploadedDocumentsNeedIndex()) return;
        transactions.executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT tenant_id FROM ai_tenant WHERE tenant_id=? FOR UPDATE",
                    String.class, TenantContext.get());
            if (uploadedDocumentsNeedIndex()) {
                rebuildUploadedDocuments();
            }
        });
    }

    private boolean uploadedDocumentsNeedIndex() {
        Integer missing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ai_kb_doc d JOIN ai_kb_owner o ON o.doc_id=d.id"
                        + " WHERE o.tenant_id=? AND d.status='READY' AND d.char_count>0"
                        + " AND NOT EXISTS (SELECT 1 FROM ai_rag_chunk c WHERE c.doc_id=o.rag_doc_id"
                        + " AND c.embed_model IN (?,?) AND c.vector_dim=?)",
                Integer.class, TenantContext.get(), uploadedDocumentIndexKey(), indexKey(), embedder.dim());
        return missing != null && missing > 0;
    }

    private Map<String, Object> rebuildIndex(List<RagDoc> docs, boolean documents, long begin) {
        int chunkSize = props.getRag().getChunkSize();
        int overlap = props.getRag().getChunkOverlap();
        int maxContent = props.getSource().getMaxContentChars();
        Timestamp now = new Timestamp(begin);

        for (String table : new String[]{"ai_rag_chunk", "ai_rag_doc"}) {
            if (documents) {
                jdbc.update("DELETE FROM " + table + " WHERE doc_id IN (SELECT rag_doc_id FROM ai_kb_owner WHERE tenant_id=?)",
                        TenantContext.get());
            } else {
                jdbc.update("DELETE FROM " + table + " WHERE doc_id NOT LIKE 'kb:%'");
            }
        }

        List<Object[]> docRows = new ArrayList<>();
        List<Object[]> chunkRows = new ArrayList<>();
        int chunkCount = 0;
        String modelKey = documents ? uploadedDocumentIndexKey() : indexKey();
        for (RagDoc doc : docs) {
            String text = doc.getText() == null ? "" : doc.getText();
            if (text.length() > maxContent) {
                text = text.substring(0, maxContent);
            }
            docRows.add(new Object[]{doc.getDocId(), doc.getDocType(), doc.getSourceId(), doc.getTitle(),
                    doc.getDestName(), cut(doc.getSummary(), 2000), doc.getUrl(), sha1(text), now});

            List<String> pieces = TextChunker.split(text, chunkSize, overlap);
            if (pieces.isEmpty()) {
                pieces = Collections.singletonList(HtmlText.oneLine(doc.getSummary(), chunkSize));
            }
            int chunkIndex = 0;
            for (String piece : pieces) {
                float[] vector = embedder.embed(doc.getTitle() + " " + doc.getDestName() + " " + piece);
                chunkRows.add(new Object[]{doc.getDocId(), doc.getDocType(), doc.getTitle(), doc.getDestName(),
                        doc.getUrl(), chunkIndex++, piece, TextChunker.tokenLength(piece), toJson(vector),
                        vector.length, modelKey, now});
                chunkCount++;
            }
        }

        if (!docRows.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO ai_rag_doc(doc_id,doc_type,source_id,title,dest_name,summary,url,content_hash,updated_at)"
                    + " VALUES(?,?,?,?,?,?,?,?,?)", docRows);
        }
        if (!chunkRows.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO ai_rag_chunk(doc_id,doc_type,title,dest_name,url,chunk_index,content,token_len,vector,vector_dim,embed_model,updated_at)"
                    + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", chunkRows);
        }

        if (documents) {
            for (RagDoc doc : docs) {
                jdbc.update("UPDATE ai_kb_doc SET chunk_count=(SELECT COUNT(*) FROM ai_rag_chunk WHERE doc_id=?)"
                        + " WHERE id=?", doc.getDocId(), doc.getSourceId());
            }
        }
        long cost = System.currentTimeMillis() - begin;
        if (!documents) {
            jdbc.update("INSERT INTO ai_rag_meta(built_at,doc_count,chunk_count,vector_dim,embed_model,cost_ms) VALUES(?,?,?,?,?,?)",
                    now, docs.size(), chunkCount, embedder.dim(), indexKey(), cost);
        }
        int loaded = documents ? chunkCount : loadIndex();
        Map<String, Object> stat = new LinkedHashMap<>();
        stat.put("docCount", docs.size());
        stat.put("chunkCount", chunkCount);
        stat.put("loaded", loaded);
        stat.put("vectorDim", embedder.dim());
        stat.put("embedModel", embedder.name());
        stat.put("costMs", cost);
        if (!documents) {
            lastBuildRef.set(stat);
        }
        log.info("RAG 索引重建完成: 文档 {} 篇, 切块 {} 个, 向量模型 {}, 耗时 {} ms",
                docs.size(), chunkCount, embedder.name(), cost);
        return stat;
    }

    /** 启动时调用：库里没有索引就建；维度或向量模型变了也重建；否则直接加载内存 */
    public void ensureIndex() {
        // 文档索引按租户读取；不在无身份的启动线程中扫描或发布。
        if (documentDomain()) return;
        try {
            Long cnt = jdbc.queryForObject("SELECT COUNT(*) FROM ai_rag_chunk WHERE doc_id NOT LIKE 'kb:%'", Long.class);
            if (cnt == null || cnt == 0) {
                if (props.getRag().isAutoBuild()) {
                    rebuild();
                } else {
                    loadIndex();
                }
                return;
            }
            if (needsRebuild()) {
                log.info("检测到向量维度/模型与当前配置不一致，自动重建索引");
                rebuild();
                return;
            }
            loadIndex();
        } catch (Exception e) {
            log.warn("RAG 索引初始化失败（不影响服务启动，可稍后调用 /ai/rag/rebuild 重建）: {}", e.getMessage());
        }
    }

    /** 已有的索引是不是用另一个向量模型/维度建的 */
    private boolean needsRebuild() {
        try {
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT vector_dim, embed_model FROM ai_rag_chunk WHERE doc_id NOT LIKE 'kb:%' ORDER BY id LIMIT 1");
            Object dim = row.get("vector_dim");
            Object model = row.get("embed_model");
            if (dim == null || model == null) {
                return true;
            }
            int storedDim = ((Number) dim).intValue();
            return storedDim != embedder.dim() || !indexKey().equals(String.valueOf(model));
        } catch (Exception e) {
            return false;
        }
    }

    /** 从数据库把切块和向量读进内存 */
    private static boolean documentDomain() {
        return DomainRuntime.DOC.equals(DomainRuntime.get());
    }

    private int loadIndex() {
        snapshot = readSnapshot(false);
        return snapshot.chunks.size();
    }

    private Snapshot readSnapshot(boolean documents) {
        List<Chunk> chunks = new ArrayList<>();
        String filter = documents
                ? "doc_id IN (SELECT rag_doc_id FROM ai_kb_owner WHERE tenant_id=?)"
                : "doc_id NOT LIKE 'kb:%'";
        String modelFilter = documents ? "embed_model IN (?,?)" : "embed_model=?";
        Object[] params = documents
                ? new Object[]{uploadedDocumentIndexKey(), indexKey(), embedder.dim(), TenantContext.get()}
                : new Object[]{indexKey(), embedder.dim()};
        jdbc.query("SELECT id,doc_id,doc_type,title,dest_name,url,chunk_index,content,token_len,vector FROM ai_rag_chunk"
                        + " WHERE " + modelFilter + " AND vector_dim=? AND " + filter + " ORDER BY doc_id,chunk_index",
                (RowCallbackHandler) rs -> {
                    Chunk c = new Chunk();
                    c.setId(rs.getLong("id"));
                    c.setDocId(rs.getString("doc_id"));
                    c.setDocType(rs.getString("doc_type"));
                    c.setTitle(rs.getString("title"));
                    c.setDestName(rs.getString("dest_name"));
                    c.setUrl(rs.getString("url"));
                    c.setChunkIndex(rs.getInt("chunk_index"));
                    c.setContent(rs.getString("content"));
                    c.setTokenLen(rs.getInt("token_len"));
                    c.setVector(fromJson(rs.getString("vector")));
                    chunks.add(c);
                }, params);
        List<String> texts = new ArrayList<>(chunks.size());
        for (Chunk c : chunks) {
            texts.add(c.searchText());
        }
        return new Snapshot(chunks, texts);
    }

    // ------------------------------------------------------------------ 检索

    public List<Hit> search(String query, int topK) {
        ensureUploadedDocumentIndex();
        Snapshot documents = readSnapshot(true);
        if (documentDomain()) return searchSnapshot(query, topK, documents);
        List<Chunk> chunks = new ArrayList<>(snapshot.chunks);
        chunks.addAll(documents.chunks);
        List<String> texts = new ArrayList<>(chunks.size());
        for (Chunk chunk : chunks) texts.add(chunk.searchText());
        return searchSnapshot(query, topK, new Snapshot(chunks, texts));
    }

    /** 文档工具仅返回当前租户导入的文档。 */
    public List<Hit> searchUploadedDocuments(String query, int topK) {
        ensureUploadedDocumentIndex();
        return searchSnapshot(query, topK, readSnapshot(true));
    }

    private List<Hit> searchSnapshot(String query, int topK, Snapshot current) {
        List<Chunk> chunks = current.chunks;
        if (chunks.isEmpty()) return Collections.emptyList();
        int k = topK > 0 ? topK : props.getRag().getTopK();
        float[] qVec = embedder.embed(query);
        double[] vectorScores = new double[chunks.size()];
        List<String> qTokens = Tokenizer.tokenize(query);
        double[] lexical = current.bm25.scores(qTokens);

        double maxVec = 0;
        double maxLex = 0;
        for (int i = 0; i < chunks.size(); i++) {
            vectorScores[i] = cosine(chunks.get(i).getVector(), qVec);
            maxVec = Math.max(maxVec, vectorScores[i]);
            maxLex = Math.max(maxLex, lexical[i]);
        }

        double w = props.getRag().getVectorWeight();
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            double v = maxVec > 0 ? vectorScores[i] / maxVec : 0;
            double l = maxLex > 0 ? lexical[i] / maxLex : 0;
            double score = w * v + (1 - w) * l;
            if (score < props.getRag().getMinScore()) {
                continue;
            }
            Chunk c = chunks.get(i);
            hits.add(Hit.builder()
                    .chunk(c)
                    .score(round(score))
                    .vectorScore(round(v))
                    .lexicalScore(round(l))
                    .snippet(snippet(c.getContent(), qTokens))
                    .matchedBy(vectorScores[i] > 0 && lexical[i] > 0 ? "vector+bm25" : (lexical[i] > 0 ? "bm25" : "vector"))
                    .build());
        }
        hits.sort((a, b) -> Double.compare(b.getScore(), a.getScore()));

        // 同一篇文档最多取两块，避免 5 条结果全是同一篇攻略
        List<Hit> result = new ArrayList<>();
        Map<String, Integer> perDoc = new HashMap<>();
        for (Hit h : hits) {
            int used = perDoc.getOrDefault(h.getChunk().getDocId(), 0);
            if (used >= 2) {
                continue;
            }
            perDoc.put(h.getChunk().getDocId(), used + 1);
            result.add(h);
            if (result.size() >= k) {
                break;
            }
        }
        return result;
    }

    public Map<String, Object> stats() {
        Map<String, Object> map = new LinkedHashMap<>();
        Snapshot current = documentDomain() ? readSnapshot(true) : snapshot;
        map.put("chunkInMemory", current.chunks.size());
        map.put("bm25Docs", current.bm25.size());
        map.put("embedModel", embedder.name());
        map.put("vectorDim", embedder.dim());
        if (documentDomain()) {
            map.put("chunkInDb", current.chunks.size());
            map.put("docInDb", jdbc.queryForObject("SELECT COUNT(*) FROM ai_rag_doc WHERE doc_id IN"
                    + " (SELECT rag_doc_id FROM ai_kb_owner WHERE tenant_id=?)", Long.class, TenantContext.get()));
            return map;
        }
        try {
            map.put("chunkInDb", jdbc.queryForObject("SELECT COUNT(*) FROM ai_rag_chunk WHERE doc_id NOT LIKE 'kb:%'", Long.class));
            map.put("docInDb", jdbc.queryForObject("SELECT COUNT(*) FROM ai_rag_doc WHERE doc_id NOT LIKE 'kb:%'", Long.class));
            map.put("lastBuild", jdbc.queryForList("SELECT * FROM ai_rag_meta ORDER BY id DESC LIMIT 1"));
        } catch (Exception e) {
            map.put("dbError", e.getMessage());
        }
        if (!lastBuildRef.get().isEmpty()) {
            map.put("lastBuildInThisRun", lastBuildRef.get());
        }
        return map;
    }

    // ------------------------------------------------------------------ 数据装载

    /** 由各语料实现（攻略 / 游记 / OTA 文档）提供文档，当前领域下启用哪些由各自 enabled() 决定 */
    private List<RagDoc> loadDocs() {
        List<RagDoc> docs = new ArrayList<>();
        for (RagSource source : sources) {
            if (!source.enabled()) {
                continue;
            }
            List<RagDoc> part = source.load();
            log.info("语料[{}] 载入 {} 篇", source.name(), part.size());
            docs.addAll(part);
        }
        return docs;
    }

    private static void appendLine(StringBuilder sb, String line) {
        if (line != null && !line.trim().isEmpty()) {
            sb.append(line.trim()).append('\n');
        }
    }

    // ------------------------------------------------------------------ 工具方法

    private static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return 0;
        }
        double dot = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
        }
        return Math.max(0, dot);
    }

    private static double round(double v) {
        return Math.round(v * 10000d) / 10000d;
    }

    private String toJson(float[] vec) {
        try {
            return mapper.writeValueAsString(vec);
        } catch (Exception e) {
            return "[]";
        }
    }

    private float[] fromJson(String json) {
        if (json == null || json.isEmpty()) {
            return new float[0];
        }
        try {
            return mapper.readValue(json, float[].class);
        } catch (Exception e) {
            return new float[0];
        }
    }

    private static String snippet(String content, List<String> tokens) {
        if (content == null) {
            return "";
        }
        Set<String> uniq = new LinkedHashSet<>(tokens);
        int pos = -1;
        for (String t : uniq) {
            if (t.length() < 2) {
                continue;
            }
            int p = content.indexOf(t);
            if (p >= 0 && (pos < 0 || p < pos)) {
                pos = p;
            }
        }
        if (pos < 0) {
            return HtmlText.oneLine(content, 160);
        }
        int start = Math.max(0, pos - 60);
        int end = Math.min(content.length(), pos + 160);
        return (start > 0 ? "…" : "") + content.substring(start, end).replaceAll("\\s+", " ") + (end < content.length() ? "…" : "");
    }

    private static String cut(String v, int max) {
        if (v == null) {
            return null;
        }
        return v.length() <= max ? v : v.substring(0, max);
    }

    private static String sha1(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
