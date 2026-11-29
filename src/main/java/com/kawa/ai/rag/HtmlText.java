package com.kawa.ai.rag;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 把攻略正文（Html 富文本）洗成纯文本，供切块和向量化使用。
 */
public final class HtmlText {

    private static final Pattern SCRIPT_OR_STYLE = Pattern.compile(
            "<(script|style)[^>]*>[\\s\\S]*?</\\1>", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMMENT = Pattern.compile("<!--[\\s\\S]*?-->");
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern BLANK = Pattern.compile("[\\t\\x0B\\f\\r]+");
    private static final Pattern MANY_BLANK_LINES = Pattern.compile("\\n{3,}");
    private static final Pattern INVISIBLE = Pattern.compile("[\\u200B-\\u200F\\uFEFF]");

    private static final Map<String, String> ENTITIES = new HashMap<>();

    static {
        ENTITIES.put("&nbsp;", " ");
        ENTITIES.put("&amp;", "&");
        ENTITIES.put("&lt;", "<");
        ENTITIES.put("&gt;", ">");
        ENTITIES.put("&quot;", "\"");
        ENTITIES.put("&#39;", "'");
        ENTITIES.put("&apos;", "'");
        ENTITIES.put("&ldquo;", "“");
        ENTITIES.put("&rdquo;", "”");
        ENTITIES.put("&hellip;", "…");
        ENTITIES.put("&mdash;", "—");
    }

    private HtmlText() {
    }

    public static String toPlain(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        String s = INVISIBLE.matcher(html).replaceAll("");
        s = COMMENT.matcher(s).replaceAll(" ");
        s = SCRIPT_OR_STYLE.matcher(s).replaceAll(" ");
        // 块级标签换成换行，保留段落结构
        s = s.replaceAll("(?i)<(br|/p|/div|/li|/h[1-6]|/tr)\\s*/?>", "\n");
        s = TAG.matcher(s).replaceAll(" ");
        for (Map.Entry<String, String> e : ENTITIES.entrySet()) {
            s = s.replace(e.getKey(), e.getValue());
        }
        s = s.replaceAll("&#(\\d{1,5});", " ");
        s = BLANK.matcher(s).replaceAll(" ");
        s = s.replaceAll("[ ]{2,}", " ");
        s = MANY_BLANK_LINES.matcher(s).replaceAll("\n\n");
        return s.trim();
    }

    /** 单行摘要：压掉换行，截断 */
    public static String oneLine(String text, int max) {
        if (text == null) {
            return "";
        }
        String s = text.replaceAll("\\s+", " ").trim();
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
