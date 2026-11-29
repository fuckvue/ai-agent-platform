package com.kawa.ai.kb;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * 从 PDF / DOCX 里把图片抽出来存盘，让知识库文档能「带图」。
 *
 * <p>只抽内嵌图片（截图、流程图），不做 OCR——扫描件暂时还是纯图片，正文提取不到。
 */
@Slf4j
@Component
public class ImageExtractor {

    /** 抽出来的一张图 */
    public static class Extracted {
        public String name;
        public int pageNo;
        public long size;
        public Path file;
    }

    private static final int MAX_IMAGES = 60;
    private static final long MIN_BYTES = 3 * 1024;

    /** 抽取到 baseDir/{docId}/ 下，返回图片清单 */
    public List<Extracted> extract(InputStream in, String fileName, long docId, String baseDir) {
        String lower = fileName == null ? "" : fileName.toLowerCase();
        List<Extracted> out = new ArrayList<>();
        Path dir = Paths.get(baseDir, String.valueOf(docId));
        try {
            Files.createDirectories(dir);
            if (lower.endsWith(".pdf")) {
                extractPdf(in, dir, out);
            } else if (lower.endsWith(".docx")) {
                extractDocx(in, dir, out);
            }
        } catch (Exception e) {
            log.warn("图片抽取失败 {}: {}", fileName, e.getMessage());
        }
        return out;
    }

    private void extractPdf(InputStream in, Path dir, List<Extracted> out) throws Exception {
        try (PDDocument doc = PDDocument.load(in)) {
            int idx = 0;
            for (int p = 0; p < doc.getNumberOfPages() && out.size() < MAX_IMAGES; p++) {
                PDPage page = doc.getPage(p);
                if (page.getResources() == null) {
                    continue;
                }
                for (org.apache.pdfbox.cos.COSName name : page.getResources().getXObjectNames()) {
                    if (out.size() >= MAX_IMAGES) {
                        break;
                    }
                    if (!page.getResources().isImageXObject(name)) {
                        continue;
                    }
                    PDImageXObject img = (PDImageXObject) page.getResources().getXObject(name);
                    BufferedImage bi = img.getImage();
                    if (bi == null || bi.getWidth() < 80 || bi.getHeight() < 80) {
                        continue;
                    }
                    String fn = "p" + (p + 1) + "-" + (++idx) + ".png";
                    File f = dir.resolve(fn).toFile();
                    ImageIO.write(bi, "png", f);
                    if (f.length() < MIN_BYTES) {
                        Files.deleteIfExists(f.toPath());
                        continue;
                    }
                    Extracted e = new Extracted();
                    e.name = fn;
                    e.pageNo = p + 1;
                    e.size = f.length();
                    e.file = f.toPath();
                    out.add(e);
                }
            }
        }
    }

    private void extractDocx(InputStream in, Path dir, List<Extracted> out) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(in)) {
            int idx = 0;
            for (XWPFPictureData pic : doc.getAllPictures()) {
                if (out.size() >= MAX_IMAGES) {
                    break;
                }
                byte[] data = pic.getData();
                if (data == null || data.length < MIN_BYTES) {
                    continue;
                }
                String ext = pic.suggestFileExtension();
                if (!"png".equalsIgnoreCase(ext) && !"jpg".equalsIgnoreCase(ext)
                        && !"jpeg".equalsIgnoreCase(ext) && !"gif".equalsIgnoreCase(ext)) {
                    ext = "png";
                }
                String fn = "img-" + (++idx) + "." + ext.toLowerCase();
                Path f = dir.resolve(fn);
                Files.write(f, data);
                Extracted e = new Extracted();
                e.name = fn;
                e.pageNo = 0;
                e.size = data.length;
                e.file = f;
                out.add(e);
            }
        }
    }
}
