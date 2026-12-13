package com.kawa.ai.kb;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.util.Locale;

/**
 * 文档正文提取：PDF / Word(.docx) / TXT / MD。
 *
 * <p>PDF 用 PDFBox，开启「临时文件模式」避免大文件把堆撑爆；
 * Word 用 POI 的 XWPF（只支持 docx，doc 需另存为 docx）。
 */
@Slf4j
@Component
public class DocumentTextExtractor {

    public boolean supported(String fileName) {
        return typeOf(fileName) != null;
    }

    /** 返回 pdf / docx / txt / md，不支持返回 null */
    public String typeOf(String fileName) {
        if (fileName == null) {
            return null;
        }
        String n = fileName.toLowerCase(Locale.ROOT);
        int dot = n.lastIndexOf('.');
        if (dot < 0) {
            return null;
        }
        String ext = n.substring(dot + 1);
        switch (ext) {
            case "pdf":
                return "pdf";
            case "docx":
                return "docx";
            case "txt":
            case "md":
            case "markdown":
                return "txt";
            default:
                return null;
        }
    }

    public String extract(InputStream in, String fileName) throws Exception {
        String type = typeOf(fileName);
        if (type == null) {
            throw new IllegalArgumentException("只支持 pdf / docx / txt / md 格式");
        }
        switch (type) {
            case "pdf":
                return clean(extractPdf(in));
            case "docx":
                return clean(extractDocx(in));
            default:
                return clean(decodeText(readAll(in)));
        }
    }

    private String decodeText(byte[] bytes) throws CharacterCodingException {
        if (bytes.length >= 2 && ((bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xFE)
                || (bytes[0] == (byte) 0xFE && bytes[1] == (byte) 0xFF))) {
            return StandardCharsets.UTF_16.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
        for (String encoding : new String[]{"UTF-8", "GB18030", "Big5"}) {
            try {
                return Charset.forName(encoding).newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes)).toString();
            } catch (CharacterCodingException e) {
                // 尝试下一种常见中文文本编码。
            }
        }
        throw new IllegalArgumentException("无法识别文本编码，请另存为 UTF-8 后上传");
    }

    private String extractPdf(InputStream in) throws Exception {
        // setupTempFileOnly：正文缓存放临时文件，12MB/300 页的 PDF 也不会撑爆堆
        try (PDDocument doc = PDDocument.load(in, MemoryUsageSetting.setupTempFileOnly())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            stripper.setLineSeparator("\n");
            return stripper.getText(doc);
        } catch (InvalidPasswordException e) {
            throw new IllegalStateException("PDF 有密码，无法解析");
        }
    }

    private String extractDocx(InputStream in) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(in);
             XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
            return extractor.getText();
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    /**
     * 清理：去掉控制字符、压缩连续空格，保留换行（问答类文档换行有意义）
     */
    private static String clean(String text) {
        if (text == null) {
            return "";
        }
        String s = text.replace("\r\n", "\n").replace('\r', '\n')
                .replace('\u00A0', ' ')
                .replaceAll("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]", "")
                .replaceAll("[ \\t]{2,}", " ")
                .replaceAll("\\n{3,}", "\n\n");
        // 去掉 BOM
        if (!s.isEmpty() && s.charAt(0) == '\uFEFF') {
            s = s.substring(1);
        }
        return s.trim();
    }
}
