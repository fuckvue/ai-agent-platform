package com.kawa.ai.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kawa.ai.kb.KnowledgeBaseService;
import com.kawa.ai.kb.ModuleImporter;
import com.kawa.ai.kb.WebPageImporter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 让模型能直接往知识库里写东西。
 *
 * <p>之前的坑：用户说「把这篇加入知识库」，模型只能抓取 + 读取，没法落库，
 * 于是让用户手动复制存成 .md 再上传——多此一举。这个工具补上写入口。
 *
 * <p>三种用法：
 * <ul>
 *   <li>url + module=true：整模块导入（微软 Learn 模块、GitHub 目录）</li>
 *   <li>url：导入单页</li>
 *   <li>title + content：把对话里整理好的文本直接入库</li>
 * </ul>
 */
@Slf4j
@Component
public class KbImportTool implements AgentTool {

    private final WebPageImporter pageImporter;
    private final ModuleImporter moduleImporter;
    private final KnowledgeBaseService kb;

    public KbImportTool(WebPageImporter pageImporter, ModuleImporter moduleImporter,
                        KnowledgeBaseService kb) {
        this.pageImporter = pageImporter;
        this.moduleImporter = moduleImporter;
        this.kb = kb;
    }

    @Override
    public String domain() {
        return "*";
    }

    @Override
    public boolean writeOperation() {
        return true;
    }

    @Override
    public String requiredRole() {
        // 写知识库算写操作：公网演示是 viewer，看不见这个工具
        return "operator";
    }

    @Override
    public String name() {
        return "kb_import";
    }

    @Override
    public String description() {
        return "把内容写入知识库。用户说「把这个链接加入知识库」「把这篇存起来」「整篇教程都导进去」时直接调用，"
                + "不要让用户手动保存文件。参数：url（网页/教程入口）或 title+content（对话里整理好的文本）；"
                + "整模块/整个目录导入时加 module=true。";
    }

    @Override
    public ObjectNode inputSchema() {
        ObjectNode s = Schemas.schema();
        Schemas.str(s, "url", "网页或教程入口地址，可空（和 content 二选一）");
        Schemas.str(s, "title", "文档标题，可空（用 content 模式时建议给）");
        Schemas.str(s, "content", "要入库的正文，可空（和 url 二选一）");
        Schemas.str(s, "module", "true 表示整模块/整目录导入，默认 false");
        return s;
    }

    @Override
    public ToolOutcome invoke(JsonNode args) {
        String url = args.path("url").asText("").trim();
        String title = args.path("title").asText("").trim();
        String content = args.path("content").asText("").trim();
        boolean module = "true".equalsIgnoreCase(args.path("module").asText(""));

        ObjectNode root = Json.MAPPER.createObjectNode();
        root.put("tool", name());

        try {
            // 1) 对话文本直接入库
            if (!content.isEmpty()) {
                String name = title.isEmpty()
                        ? "对话导入-" + new SimpleDateFormat("MMdd-HHmm").format(new Date())
                        : title;
                Map<String, Object> r = kb.importText(name, content, "chat");
                root.put("imported", 1);
                root.put("docId", String.valueOf(r.get("id")));
                root.put("text", "已写入知识库：**" + name + "**（" + content.length() + " 字"
                        + (r.get("indexed") != null ? "，已重建索引" : "") + "）。");
                return ToolOutcome.of(root);
            }

            if (url.isEmpty()) {
                return ToolOutcome.error("url 和 content 至少要给一个");
            }

            // 2) 整模块导入
            if (module) {
                Map<String, Object> r = moduleImporter.importAll(url);
                int imported = (int) r.get("imported");
                int failed = (int) r.get("failed");
                long chars = 0;
                Object pages = r.get("pages");
                if (pages instanceof List) {
                    for (Object o : (List<?>) pages) {
                        Object c = ((Map<?, ?>) o).get("charCount");
                        if (c instanceof Number) {
                            chars += ((Number) c).longValue();
                        }
                    }
                }
                root.put("imported", imported);
                root.put("failed", failed);
                root.put("charCount", chars);
                root.put("text", "整模块导入完成：成功 " + imported + " 页、失败 " + failed
                        + "，共 " + chars + " 字，已进入知识库并可检索。");
                return ToolOutcome.of(root);
            }

            // 3) 单页导入
            Map<String, Object> page = pageImporter.fetch(url);
            String name = title.isEmpty() ? (String) page.get("title") : title;
            Map<String, Object> r = kb.importText(name, (String) page.get("markdown"), url);
            root.put("imported", 1);
            root.put("docId", String.valueOf(r.get("id")));
            root.put("charCount", String.valueOf(r.get("charCount")));
            root.put("text", "已抓取并写入知识库：**" + name + "**（" + r.get("charCount") + " 字"
                    + (r.get("indexed") != null ? "，已重建索引" : "") + "）。");
            return ToolOutcome.of(root);
        } catch (Exception e) {
            log.warn("知识库导入失败: {}", e.getMessage());
            return ToolOutcome.error("导入失败：" + e.getMessage());
        }
    }
}
