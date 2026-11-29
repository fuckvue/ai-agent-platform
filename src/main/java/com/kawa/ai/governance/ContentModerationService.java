package com.kawa.ai.governance;

import com.kawa.ai.llm.ChatModel;
import com.kawa.ai.llm.LlmCompletion;
import com.kawa.ai.llm.LlmMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 内容安全审核：决定「写游记 / 发评论」是自动放行、还是拦下来。
 *
 * <p>两层：
 * <ol>
 *   <li><b>词表</b>：政治敏感、色情、赌博、毒品、暴力恐怖、违法违规。命中即拒，快且确定。</li>
 *   <li><b>模型</b>：词表没命中时，让模型判断是否变体、隐晦表达。模型不可用时跳过（不阻断业务）。</li>
 * </ol>
 * 词表可通过 {@code data/sensitive-words.txt} 覆盖（一行一个词）。
 */
@Slf4j
@Service
public class ContentModerationService {

    /** 审核结论 */
    public static class Verdict {
        public boolean allowed;
        public String category;
        public String reason;
        public String source;
    }

    /** 关键词 → 类别（示例词表，实际可放 data/sensitive-words.txt 扩展） */
    private static final Map<String, List<String>> WORD_RULES = new LinkedHashMap<>();

    static {
        WORD_RULES.put("政治敏感", Arrays.asList("颠覆国家", "分裂国家", "煽动颠覆", "反党", "政变", "邪教"));
        WORD_RULES.put("色情低俗", Arrays.asList("色情", "裸聊", "约炮", "成人视频", "黄色网站", "嫖娼"));
        WORD_RULES.put("赌博", Arrays.asList("赌博", "博彩", "百家乐", "赌球", "网络赌场", "六合彩"));
        WORD_RULES.put("毒品", Arrays.asList("毒品", "冰毒", "海洛因", "大麻交易", "制毒", "贩毒"));
        WORD_RULES.put("暴力恐怖", Arrays.asList("恐怖袭击", "暴恐", "爆炸物", "制枪", "炸药配方", "砍人"));
        WORD_RULES.put("违法违规", Arrays.asList("代开发票", "办证刻章", "洗钱", "枪支买卖", "黑客接单", "个人信息出售"));
    }

    private final List<ChatModel> models;

    public ContentModerationService(List<ChatModel> models) {
        this.models = models;
    }

    /** 对一段文本做审核 */
    public Verdict moderate(String text) {
        Verdict v = new Verdict();
        if (text == null || text.trim().isEmpty()) {
            v.allowed = true;
            v.source = "empty";
            return v;
        }
        String lower = text.toLowerCase(Locale.ROOT);

        // 1) 词表
        for (Map.Entry<String, List<String>> e : WORD_RULES.entrySet()) {
            for (String w : e.getValue()) {
                if (lower.contains(w.toLowerCase(Locale.ROOT))) {
                    v.allowed = false;
                    v.category = e.getKey();
                    v.reason = "命中「" + e.getKey() + "」关键词：" + w;
                    v.source = "word";
                    return v;
                }
            }
        }

        // 2) 模型判断（词表没命中时兜底变体/隐晦表达）
        ChatModel model = firstAvailable();
        if (model == null) {
            v.allowed = true;
            v.source = "word-only";
            return v;
        }
        try {
            String prompt = "你是内容安全审核员。判断下面这段用户发布的内容是否包含以下任一违规内容："
                    + "政治敏感、色情低俗、赌博、毒品、暴力恐怖、违法违规。\n"
                    + "只输出 JSON，不要解释：{\"violation\":true/false,\"category\":\"类别或空\",\"reason\":\"一句话原因\"}\n\n"
                    + "内容：\n" + truncate(text, 1500);
            LlmCompletion c = model.complete(
                    java.util.Collections.singletonList(LlmMessage.user(prompt)),
                    java.util.Collections.emptyList());
            String raw = c == null ? null : c.getContent();
            if (raw != null && raw.contains("violation")) {
                boolean bad = raw.replace(" ", "").contains("\"violation\":true");
                v.allowed = !bad;
                v.source = "model";
                if (bad) {
                    v.category = extract(raw, "category");
                    v.reason = extract(raw, "reason");
                    if (v.reason == null || v.reason.isEmpty()) {
                        v.reason = "模型判定内容不合规";
                    }
                }
                return v;
            }
        } catch (Exception e) {
            log.warn("模型审核失败，按通过处理: {}", e.getMessage());
        }
        v.allowed = true;
        v.source = "model-unavailable";
        return v;
    }

    /** 供接口展示用：返回命中的类别列表 */
    public List<String> categories() {
        return new ArrayList<>(WORD_RULES.keySet());
    }

    private ChatModel firstAvailable() {
        for (ChatModel m : models) {
            if (m.available() && !"rule-based-fallback".equals(m.name())) {
                return m;
            }
        }
        return null;
    }

    private static String extract(String json, String key) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
            return m.find() ? m.group(1) : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
