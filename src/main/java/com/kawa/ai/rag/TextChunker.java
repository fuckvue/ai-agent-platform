package com.kawa.ai.rag;

import java.util.ArrayList;
import java.util.List;

/**
 * 文本切块：按字符长度滑窗，尽量在句子边界断开，块之间保留重叠。
 */
public final class TextChunker {

    private static final String BOUNDARIES = "。！？；!?;\n";

    private TextChunker() {
    }

    public static List<String> split(String raw, int size, int overlap) {
        List<String> chunks = new ArrayList<>();
        String text = normalize(raw);
        if (text.isEmpty()) {
            return chunks;
        }
        if (size <= 0) {
            size = 400;
        }
        if (overlap < 0) {
            overlap = 0;
        }
        if (overlap >= size) {
            overlap = size / 4;
        }
        if (text.length() <= size) {
            chunks.add(text);
            return chunks;
        }

        int step = Math.max(1, size - overlap);
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(text.length(), start + size);
            if (end < text.length()) {
                int boundary = findBoundary(text, end, Math.min(text.length(), end + 80));
                if (boundary > start + step / 2) {
                    end = boundary;
                }
            }
            String piece = text.substring(start, end).trim();
            if (!piece.isEmpty()) {
                chunks.add(piece);
            }
            if (end >= text.length()) {
                break;
            }
            start = Math.max(end - overlap, start + 1);
        }
        return chunks;
    }

    /** 从 end 往后找最近的句末标点；找不到就回退一点避免把词切碎 */
    private static int findBoundary(String text, int end, int limit) {
        for (int i = end; i < limit; i++) {
            if (BOUNDARIES.indexOf(text.charAt(i)) >= 0) {
                return i + 1;
            }
        }
        return end;
    }

    private static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.replace('\u00A0', ' ')
                .replace("\r\n", "\n")
                .replace('\r', '\n');
        s = s.replaceAll("[ \\t]{2,}", " ");
        s = s.replaceAll("\n{3,}", "\n\n");
        return s.trim();
    }

    /** 粗略估算 token 长度，用于统计展示 */
    public static int tokenLength(String text) {
        return text == null ? 0 : text.length();
    }
}
