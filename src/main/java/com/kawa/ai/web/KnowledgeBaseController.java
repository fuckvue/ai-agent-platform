package com.kawa.ai.web;

import com.kawa.ai.kb.KnowledgeBaseService;
import com.kawa.ai.kb.WebPageImporter;
import com.kawa.ai.utils.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * 文档知识库接口：上传 Word/PDF 增加知识库。
 *
 * <pre>
 * curl -X POST http://127.0.0.1:8063/ai/kb/upload -F "file=@Java面试题.pdf"
 * curl http://127.0.0.1:8063/ai/kb/list
 * </pre>
 */
@Slf4j
@RestController
@RequestMapping("/ai/kb")
public class KnowledgeBaseController {

    private final KnowledgeBaseService kb;
    private final WebPageImporter importer;
    private final com.kawa.ai.kb.ModuleImporter moduleImporter;

    public KnowledgeBaseController(KnowledgeBaseService kb, WebPageImporter importer,
                                    com.kawa.ai.kb.ModuleImporter moduleImporter) {
        this.kb = kb;
        this.importer = importer;
        this.moduleImporter = moduleImporter;
    }

    /** 上传并建索引 */
    @PostMapping("/upload")
    public R<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) {
        try {
            return R.ok(kb.upload(file));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return R.error(R.CODE_ERROR_PARAM, e.getMessage());
        } catch (Exception e) {
            log.warn("文档上传失败: {}", e.getMessage());
            return R.error(R.CODE_ERROR, "上传失败：" + e.getMessage());
        }
    }

    /** 文档列表 */
    /** 发个链接就入库：抓取网页 → 转 Markdown → 存知识库 */
    @PostMapping("/import-url")
    public R<Map<String, Object>> importUrl(@RequestParam String url) {
        try {
            Map<String, Object> page = importer.fetch(url);
            Map<String, Object> r = kb.importText((String) page.get("title"),
                    (String) page.get("markdown"), url);
            r.put("markdown", page.get("markdown"));
            return R.ok(r);
        } catch (Exception e) {
            return R.error(R.CODE_ERROR_PARAM, e.getMessage());
        }
    }

    /** 只抓取不入库，先看看效果 */
    @GetMapping("/preview-url")
    public R<Map<String, Object>> previewUrl(@RequestParam String url) {
        try {
            Map<String, Object> page = importer.fetch(url);
            String md = (String) page.get("markdown");
            if (md.length() > 4000) {
                page.put("markdown", md.substring(0, 4000) + "\n…（已截断预览）");
            }
            return R.ok(page);
        } catch (Exception e) {
            return R.error(R.CODE_ERROR_PARAM, e.getMessage());
        }
    }

    /** 整模块导入：给教程/仓库入口，自动把下属页面全部入库 */
    @PostMapping("/import-module")
    public R<Map<String, Object>> importModule(@RequestParam String url) {
        try {
            return R.ok(moduleImporter.importAll(url));
        } catch (Exception e) {
            return R.error(R.CODE_ERROR_PARAM, e.getMessage());
        }
    }

    /** 只发现范围，不入库 */
    @GetMapping("/discover")
    public R<List<Map<String, String>>> discover(@RequestParam String url) {
        return R.ok(moduleImporter.discover(url));
    }

    /** 离线导入：扫描本地目录，把里面的文档全部入库 */
    @PostMapping("/import-dir")
    public R<Map<String, Object>> importDir(@RequestParam String dir) {
        java.io.File d = new java.io.File(dir);
        if (!d.isDirectory()) {
            return R.error(R.CODE_ERROR_PARAM, "目录不存在: " + dir);
        }
        java.io.File[] files = d.listFiles();
        int ok = 0;
        int skip = 0;
        List<String> errors = new java.util.ArrayList<>();
        if (files != null) {
            for (java.io.File f : files) {
                if (!f.isFile()) {
                    continue;
                }
                try {
                    Map<String, Object> r = kb.importFile(f);
                    if (r == null) {
                        skip++;
                    } else {
                        ok++;
                    }
                } catch (Exception e) {
                    errors.add(f.getName() + ": " + e.getMessage());
                }
            }
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("dir", dir);
        out.put("imported", ok);
        out.put("skipped", skip);
        out.put("errors", errors);
        return R.ok(out);
    }

    /** 某文档的图片列表 */
    @GetMapping("/images/{docId}")
    public R<List<Map<String, Object>>> images(@PathVariable long docId) {
        return R.ok(kb.images(docId));
    }

    /** 图片原文件 */
    @GetMapping("/image/{id}")
    public org.springframework.http.ResponseEntity<byte[]> image(@PathVariable long id) throws Exception {
        java.io.File f = kb.imageFile(id);
        if (f == null) {
            return org.springframework.http.ResponseEntity.notFound().build();
        }
        byte[] bytes = java.nio.file.Files.readAllBytes(f.toPath());
        String name = f.getName().toLowerCase();
        String ct = name.endsWith(".png") ? "image/png"
                : name.endsWith(".gif") ? "image/gif" : "image/jpeg";
        return org.springframework.http.ResponseEntity.ok()
                .header("Content-Type", ct)
                .header("Cache-Control", "public, max-age=86400")
                .body(bytes);
    }

    @GetMapping("/list")
    public R<List<Map<String, Object>>> list() {
        return R.ok(kb.list());
    }

    /** 删除文档（会重建索引） */
    @DeleteMapping("/delete/{id}")
    public R<Boolean> delete(@PathVariable long id) {
        return R.ok(kb.delete(id));
    }

    /** 知识库概况 */
    @GetMapping("/stats")
    public R<Map<String, Object>> stats() {
        return R.ok(kb.stats());
    }
}
