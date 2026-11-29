package com.kawa.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.nio.file.Files;

/**
 * 本地图片访问：没配七牛时，图片落在 uploads/ 目录，由这里对外提供。
 *
 * <p>网关把 /article/** 去掉前缀后转发到本服务，所以浏览器地址是
 * {@code http://host:9999/article/uploads/xxx.jpg}。
 */
@Slf4j
@RestController
public class LocalUploadController {

    @Value("${qiniu.local-dir:uploads}")
    private String localDir;

    @GetMapping("/uploads/{name}")
    public ResponseEntity<byte[]> view(@PathVariable String name) {
        if (name == null || name.contains("..") || name.contains("/") || name.contains("\\")) {
            return ResponseEntity.badRequest().build();
        }
        File f = new File(localDir, name);
        if (!f.exists() || !f.isFile()) {
            return ResponseEntity.notFound().build();
        }
        try {
            byte[] bytes = Files.readAllBytes(f.toPath());
            String lower = name.toLowerCase();
            String ct = lower.endsWith(".png") ? "image/png"
                    : lower.endsWith(".gif") ? "image/gif"
                    : lower.endsWith(".webp") ? "image/webp" : "image/jpeg";
            return ResponseEntity.ok()
                    .header("Content-Type", ct)
                    .header("Cache-Control", "public, max-age=86400")
                    .body(bytes);
        } catch (Exception e) {
            log.warn("读取上传图片失败 {}: {}", name, e.getMessage());
            return ResponseEntity.notFound().build();
        }
    }
}
