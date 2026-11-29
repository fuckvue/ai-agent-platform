package com.kawa.ai.rag;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 轻量分词器：面向中文场景，不引入分词库。
 *
 * <p>中文按「单字 + 相邻二元组」切，英文/数字按单词切。
 * 二元组能覆盖「广州长隆」「亲子游」这类短语，检索效果已经够用。
 */
public final class Tokenizer {

    /** 高频虚词，对检索没有区分度，直接丢弃 */
    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
            "的", "了", "是", "在", "和", "与", "就", "都", "而", "及", "或", "着", "被", "把",
            "一个", "一下", "这个", "那个", "我们", "你们", "他们", "什么", "怎么", "如何", "可以",
            "the", "a", "an", "of", "to", "and", "or", "in", "on", "is", "are", "for", "with"
    ));

    private Tokenizer() {
    }

    public static boolean isCjk(char c) {
        return c >= 0x4E00 && c <= 0x9FFF;
    }

    public static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return tokens;
        }
        StringBuilder latin = new StringBuilder();
        int len = text.length();
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                flushLatin(latin, tokens);
                tokens.add(String.valueOf(c));
                if (i + 1 < len && isCjk(text.charAt(i + 1))) {
                    tokens.add(new String(new char[]{c, text.charAt(i + 1)}));
                }
            } else if (Character.isLetterOrDigit(c)) {
                latin.append(c);
            } else {
                flushLatin(latin, tokens);
            }
        }
        flushLatin(latin, tokens);
        return tokens;
    }

    private static void flushLatin(StringBuilder buf, List<String> tokens) {
        if (buf.length() == 0) {
            return;
        }
        String word = buf.toString().toLowerCase(Locale.ROOT);
        buf.setLength(0);
        if (word.length() >= 2 && !STOP_WORDS.contains(word)) {
            tokens.add(word);
        }
    }

    public static boolean isStopWord(String token) {
        return STOP_WORDS.contains(token);
    }
}
