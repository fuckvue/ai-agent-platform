package com.kawa.ai.rag;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TextChunkerTest {

    @Test
    void shortTextBecomesSingleChunk() {
        List<String> chunks = TextChunker.split("TBOX 差分升级失败，先清理缓存重试。", 400, 80);
        assertEquals(1, chunks.size());
        assertTrue(chunks.get(0).contains("TBOX"));
    }

    @Test
    void longTextIsSplitWithBoundedSize() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            sb.append("第").append(i).append("段：线程池核心参数包括核心线程数和最大线程数。");
        }
        String raw = sb.toString();
        List<String> chunks = TextChunker.split(raw, 200, 40);

        assertTrue(chunks.size() > 1, "长文本应被切成多块");
        chunks.forEach(c -> assertTrue(c.length() <= 260, "单块不应无限长: " + c.length()));
    }

    @Test
    void emptyTextGivesNothing() {
        assertTrue(TextChunker.split("", 400, 80).isEmpty());
    }
}
