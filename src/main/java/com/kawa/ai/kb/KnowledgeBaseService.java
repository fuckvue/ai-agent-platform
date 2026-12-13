package com.kawa.ai.kb;

import com.kawa.ai.domain.DomainRuntime;
import com.kawa.ai.tenant.TenantContext;
import org.springframework.transaction.annotation.Transactional;

import com.kawa.ai.config.AiProperties;
import com.kawa.ai.rag.RagDoc;
import com.kawa.ai.rag.RagService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文档知识库：上传 → 提取正文 → 落库 → 重建索引。
 */
@Slf4j
@Service
public class KnowledgeBaseService {

    /** 单文件最大 30MB（11MB 的 300 页 PDF 也能进） */
    private static final long MAX_SIZE = 30L * 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final DocumentTextExtractor extractor;
    private final RagService ragService;
    private final AiProperties props;
    private final ImageExtractor imageExtractor;
    /** 抽出来的图片落盘目录 */
    private final String imageDir = "data/kb-images";

    public KnowledgeBaseService(JdbcTemplate jdbc, DocumentTextExtractor extractor,
                                @Lazy RagService ragService, AiProperties props,
                                ImageExtractor imageExtractor) {
        this.jdbc = jdbc;
        this.extractor = extractor;
        this.ragService = ragService;
        this.props = props;
        this.imageExtractor = imageExtractor;
    }

    /**
     * 上传并入库。解析成功后立刻为当前租户建立文档索引。
     */
    @Transactional
    public Map<String, Object> upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择文件");
        }
        String name = fixFileName(file.getOriginalFilename());
        if (!extractor.supported(name)) {
            throw new IllegalArgumentException("只支持 pdf / docx / txt / md 格式（.doc 请另存为 .docx）");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new IllegalArgumentException("文件不能超过 30MB");
        }

        long begin = System.currentTimeMillis();
        String text;
        try (InputStream in = file.getInputStream()) {
            text = extractor.extract(in, name);
        } catch (Exception e) {
            log.warn("文档解析失败 {}: {}", name, e.getMessage());
            throw new IllegalStateException("文档解析失败：" + e.getMessage(), e);
        }
        if (text == null || text.length() < 20) {
            throw new IllegalStateException("没有提取到正文（可能是扫描件 / 图片型 PDF）");
        }

        int charCount = text.length();
        Timestamp now = new Timestamp(System.currentTimeMillis());
        String sql = "INSERT INTO ai_kb_doc(name,file_type,size_bytes,char_count,chunk_count,status,error_msg,content,content_hash,created_at)"
                + " VALUES(?,?,?,?,?,?,?,?,?,?)";
        String finalName = name;
        String finalType = extractor.typeOf(name);
        String hash = sha1(text);
        // 用 GeneratedKeyHolder 取自增主键，MySQL / H2 都通用（LAST_INSERT_ID() 只有 MySQL 认）
        org.springframework.jdbc.support.GeneratedKeyHolder keyHolder = new org.springframework.jdbc.support.GeneratedKeyHolder();
        lockWritableTenant();
        jdbc.update(con -> {
            java.sql.PreparedStatement ps = con.prepareStatement(sql, new String[]{"id"});
            ps.setString(1, finalName);
            ps.setString(2, finalType);
            ps.setLong(3, file.getSize());
            ps.setInt(4, charCount);
            ps.setInt(5, 0);
            ps.setString(6, "READY");
            ps.setString(7, null);
            ps.setString(8, text);
            ps.setString(9, hash);
            ps.setTimestamp(10, now);
            return ps;
        }, keyHolder);

        long id = java.util.Objects.requireNonNull(keyHolder.getKey(), "missing document id").longValue();
        String storageKey = assignOwner(id);
        // 抽文档里的图片（失败不影响文本入库）
        int imageCount = 0;
        try (InputStream imgIn = file.getInputStream()) {
            imageCount = saveImages(id, imageExtractor.extract(imgIn, name, id, imageDir + "/" + storageKey));
        } catch (Exception e) {
            log.warn("图片抽取跳过 {}: {}", name, e.getMessage());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("name", name);
        result.put("charCount", charCount);
        result.put("costMs", System.currentTimeMillis() - begin);
        result.put("imageCount", imageCount);

        Map<String, Object> stat = "doc".equalsIgnoreCase(DomainRuntime.get())
                ? ragService.rebuild() : ragService.rebuildUploadedDocuments();
        result.put("indexed", true);
        result.put("docCount", stat.get("docCount"));
        result.put("chunkCount", stat.get("chunkCount"));
        int chunkCount = jdbc.queryForObject("SELECT COUNT(*) FROM ai_rag_chunk WHERE doc_id=?",
                Integer.class, "kb:" + id);
        result.put("chunkCount", chunkCount);
        jdbc.update("UPDATE ai_kb_doc SET chunk_count = ? WHERE id = ?", chunkCount, id);
        log.info("文档入库: {} ({} 字符, {} ms)", name, charCount, result.get("costMs"));
        return result;
    }

    /** URL 导入：把网页正文存成知识库文档（source_url 记录来源） */
    @Transactional
    public Map<String, Object> importText(String name, String text, String sourceUrl) {
        if (text == null || text.trim().length() < 20) {
            throw new IllegalStateException("抓到的正文太短，可能不是文章页（需要 JS 渲染的页面抓不到）");
        }
        long begin = System.currentTimeMillis();
        String hash = sha1(text);
        Timestamp now = new Timestamp(System.currentTimeMillis());
        org.springframework.jdbc.support.GeneratedKeyHolder keyHolder = new org.springframework.jdbc.support.GeneratedKeyHolder();
        lockWritableTenant();
        jdbc.update(con -> {
            java.sql.PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO ai_kb_doc(name,file_type,size_bytes,char_count,chunk_count,status,error_msg,"
                            + "content,content_hash,created_at,source_url,image_count) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
                    new String[]{"id"});
            ps.setString(1, name);
            ps.setString(2, "url");
            ps.setLong(3, text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
            ps.setInt(4, text.length());
            ps.setInt(5, 0);
            ps.setString(6, "READY");
            ps.setString(7, null);
            ps.setString(8, text);
            ps.setString(9, hash);
            ps.setTimestamp(10, now);
            ps.setString(11, sourceUrl);
            ps.setInt(12, 0);
            return ps;
        }, keyHolder);
        long id = java.util.Objects.requireNonNull(keyHolder.getKey(), "missing document id").longValue();
        assignOwner(id);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("name", name);
        result.put("charCount", text.length());
        result.put("sourceUrl", sourceUrl);
        result.put("costMs", System.currentTimeMillis() - begin);
        Map<String, Object> stat = "doc".equalsIgnoreCase(DomainRuntime.get())
                ? ragService.rebuild() : ragService.rebuildUploadedDocuments();
        result.put("indexed", true);
        int chunkCount = jdbc.queryForObject("SELECT COUNT(*) FROM ai_rag_chunk WHERE doc_id=?",
                Integer.class, "kb:" + id);
        result.put("chunkCount", chunkCount);
        jdbc.update("UPDATE ai_kb_doc SET chunk_count = ? WHERE id = ?", chunkCount, id);
        return result;
    }

    /** 离线导入：从本地文件读文本入库（不做浏览器上传） */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> importFile(java.io.File f) throws Exception {
        String name = f.getName();
        if (!extractor.supported(name)) {
            return null;
        }
        String text;
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            text = extractor.extract(in, name);
        }
        return importText(name, text, "file://" + f.getAbsolutePath());
    }

    /** 保存抽出来的图片，返回张数 */
    private int saveImages(long docId, List<ImageExtractor.Extracted> images) {
        if (images == null || images.isEmpty()) {
            return 0;
        }
        Timestamp now = new Timestamp(System.currentTimeMillis());
        for (ImageExtractor.Extracted e : images) {
            try {
                jdbc.update("INSERT INTO ai_kb_image(doc_id,name,page_no,size_bytes,created_at) VALUES(?,?,?,?,?)",
                        docId, e.name, e.pageNo, e.size, now);
            } catch (Exception ex) {
                log.warn("图片入库失败 {}: {}", e.name, ex.getMessage());
            }
        }
        try {
            jdbc.update("UPDATE ai_kb_doc SET image_count=? WHERE id=?", images.size(), docId);
        } catch (Exception ignored) {
            // 回填失败不影响主流程
        }
        return images.size();
    }

    /** 某文档的图片列表 */
    public List<Map<String, Object>> images(long docId) {
        return jdbc.queryForList("SELECT id, name, page_no AS \"pageNo\", size_bytes AS \"sizeBytes\""
                + " FROM ai_kb_image WHERE doc_id=? AND doc_id IN (SELECT doc_id FROM ai_kb_owner WHERE tenant_id=?) ORDER BY id", docId, TenantContext.get());
    }

    /** 图片文件路径（用于接口输出） */
    public java.io.File imageFile(long imageId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT i.doc_id AS d, i.name AS n, o.storage_key AS k FROM ai_kb_image i JOIN ai_kb_owner o ON o.doc_id=i.doc_id WHERE i.id=? AND o.tenant_id=?", imageId, TenantContext.get());
        if (rows.isEmpty()) {
            return null;
        }
        long docId = ((Number) rows.get(0).get("d")).longValue();
        String name = String.valueOf(rows.get(0).get("n"));
        java.io.File f = new java.io.File(imageDir + "/" + rows.get(0).get("k") + "/" + docId, name);
        return f.exists() ? f : null;
    }

    public List<Map<String, Object>> list() {
        ragService.ensureUploadedDocumentIndex();
        // 切块数实时算：重建索引后 ai_kb_doc.chunk_count 不一定是当前值
        return jdbc.queryForList(
                "SELECT d.id, d.name, d.file_type AS \"fileType\", d.size_bytes AS \"sizeBytes\", "
                        + "d.char_count AS \"charCount\", "
                        + "(SELECT COUNT(*) FROM ai_rag_chunk c WHERE c.doc_id = CONCAT('kb:', d.id)) AS \"chunkCount\", "
                        + "d.status, d.error_msg AS \"errorMsg\", d.created_at AS \"createdAt\" "
                        + "FROM ai_kb_doc d JOIN ai_kb_owner o ON d.id=o.doc_id WHERE o.tenant_id=? ORDER BY d.id DESC", TenantContext.get());
    }

    @Transactional
    public boolean delete(long id) {
        lockWritableTenant();
        String tenant = TenantContext.get();
        if (read(id).isEmpty()) return false;
        jdbc.update("DELETE FROM ai_rag_chunk WHERE doc_id=?", "kb:" + id);
        jdbc.update("DELETE FROM ai_rag_doc WHERE doc_id=?", "kb:" + id);
        jdbc.update("DELETE FROM ai_kb_image WHERE doc_id=?", id);
        return jdbc.update("DELETE FROM ai_kb_doc WHERE id=? AND id IN (SELECT doc_id FROM ai_kb_owner WHERE tenant_id=?)", id, tenant) == 1;
    }

    private void lockWritableTenant() {
        Boolean allowed = jdbc.queryForObject("SELECT write_enabled FROM ai_tenant WHERE tenant_id=? FOR UPDATE",
                Boolean.class, TenantContext.get());
        if (!Boolean.TRUE.equals(allowed)) throw new IllegalStateException("当前租户不允许修改知识库");
    }

    private String assignOwner(long id) {
        String storageKey = java.util.UUID.randomUUID().toString();
        jdbc.update("INSERT INTO ai_kb_owner(doc_id,tenant_id,rag_doc_id,storage_key) VALUES(?,?,?,?)",
                id, TenantContext.get(), "kb:" + id, storageKey);
        return storageKey;
    }

    public Map<String, Object> stats() {
        Map<String, Object> map = new LinkedHashMap<>();
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM ai_kb_owner WHERE tenant_id=?", Long.class, TenantContext.get());
        Long chars = jdbc.queryForObject("SELECT COALESCE(SUM(d.char_count),0) FROM ai_kb_doc d JOIN ai_kb_owner o ON d.id=o.doc_id WHERE o.tenant_id=?", Long.class, TenantContext.get());
        map.put("docCount", total);
        map.put("charCount", chars);
        map.put("domain", DomainRuntime.get());
        return map;
    }

    /** 取一篇文档的正文（给 read_document 工具用） */
    public Map<String, Object> read(long id) {
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT d.id, d.name, d.char_count AS \"charCount\", d.content FROM ai_kb_doc d JOIN ai_kb_owner o ON d.id=o.doc_id WHERE d.id=? AND o.tenant_id=?", id, TenantContext.get());
        return list.isEmpty() ? new LinkedHashMap<>() : new LinkedHashMap<>(list.get(0));
    }

    /** 供 RagSource 使用：所有 READY 文档转成 RagDoc */
    public List<RagDoc> loadAsRagDocs() {
        List<RagDoc> docs = new ArrayList<>();
        jdbc.query("SELECT d.id, d.name, d.file_type, d.char_count, d.content FROM ai_kb_doc d JOIN ai_kb_owner o ON d.id=o.doc_id WHERE d.status='READY' AND o.tenant_id=? ORDER BY d.id",
                (RowCallbackHandler) rs -> {
                    long id = rs.getLong("id");
                    String name = rs.getString("name");
                    docs.add(RagDoc.builder()
                            .docId("kb:" + id)
                            .docType("kb")
                            .sourceId(id)
                            .title(name)
                            .destName(rs.getString("file_type"))
                            .summary("上传文档，共 " + rs.getInt("char_count") + " 字")
                            .url("/ai/?kb=" + id)
                            .text(rs.getString("content"))
                            .build());
                }, TenantContext.get());
        return docs;
    }

    /**
     * 文件名编码修复。
     *
     * <p>不同的客户端 / 容器组合会用不同字符集解 multipart 的 filename：
     * 有的按 ISO-8859-1（得到 ä¸‡å­— 这种），有的按 GBK（得到 涓囧瓧 这种）。
     * 这里两种都试着还原一次，还原失败就保持原样。
     */
    private static String fixFileName(String name) {
        if (name == null || name.isEmpty() || isAscii(name)) {
            return name;
        }
        // 常见的三种错误解码：windows-1252 / ISO-8859-1 / GBK
        String[] charsets = {"windows-1252", "ISO-8859-1", "GBK"};
        for (String cs : charsets) {
            try {
                String fixed = decode(name.getBytes(cs));
                if (fixed != null && !fixed.equals(name) && containsCjk(fixed) && !looksBroken(fixed)) {
                    return fixed;
                }
            } catch (Exception ignored) {
                // 该字符集不可用时跳过
            }
        }
        return name;
    }

    private static String decode(byte[] raw) {
        try {
            String s = new String(raw, java.nio.charset.StandardCharsets.UTF_8);
            // 出现替换字符说明这串字节不是合法 UTF-8
            return s.indexOf('\uFFFD') >= 0 ? null : s;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean looksBroken(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 && c != '\t') {
                return true;
            }
        }
        return false;
    }

    private static boolean isAscii(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 127) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsCjk(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fa5') {
                return true;
            }
        }
        return false;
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
