package com.kawa.ai.web;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.nio.file.Files;

/**
 * 静态图片出口：给「维基导游导入的游记」提供封面图。
 *
 * <p>图片下载到本地 data/wikivoyage/ 再由此接口提供，避免公网用户访问不了维基的图片域名。
 */
@Slf4j
@RestController
public class AssetController {

    private static final String DIR = "data/wikivoyage";

    @GetMapping("/ai/assets/{name}")
    public ResponseEntity<byte[]> asset(@PathVariable String name) {
        // 只允许简单文件名，防路径穿越
        if (name == null || name.contains("..") || name.contains("/") || name.contains("\\")) {
            return ResponseEntity.badRequest().build();
        }
        File f = new File(DIR, name);
        if (!f.exists() || !f.isFile()) {
            return ResponseEntity.notFound().build();
        }
        try {
            byte[] bytes = Files.readAllBytes(f.toPath());
            String lower = name.toLowerCase();
            String ct = lower.endsWith(".png") ? "image/png"
                    : lower.endsWith(".webp") ? "image/webp" : "image/jpeg";
            return ResponseEntity.ok()
                    .header("Content-Type", ct)
                    .header("Cache-Control", "public, max-age=604800")
                    .body(bytes);
        } catch (Exception e) {
            log.warn("读取图片失败 {}: {}", name, e.getMessage());
            return ResponseEntity.notFound().build();
        }
    }
}
