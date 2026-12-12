package com.kawa.ai.skill;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 技能库：classpath:skills/{name}/SKILL.md，启动时扫描。
 *
 * <p>格式（frontmatter + 正文）：
 * <pre>
 * ---
 * name: ota-triage
 * description: 车载 OTA 升级失败的标准排查流程
 * when: 用户反馈升级失败时
 * ---
 * 正文（模型加载后按这里的步骤执行）
 * </pre>
 *
 * <p>模型只看到「索引」（名字 + 一句话描述），需要时才 load 正文，省 token。
 */
@Slf4j
@Component
public class SkillRegistry {

    /** 单个技能 */
    public static class Skill {
        public String name;
        public String description;
        public String when;
        public String body;
        public int chars;
    }

    private final Map<String, Skill> skills = new LinkedHashMap<>();

    @PostConstruct
    public void scan() {
        try {
            Resource[] res = new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:skills/*/SKILL.md");
            for (Resource r : res) {
                Skill s = parse(r);
                if (s != null) {
                    skills.put(s.name, s);
                }
            }
            log.info("技能库加载 {} 个: {}", skills.size(), skills.keySet());
        } catch (Exception e) {
            log.warn("技能库加载失败: {}", e.getMessage());
        }
    }

    private Skill parse(Resource r) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(r.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        String text = sb.toString();
        if (!text.startsWith("---")) {
            return null;
        }
        int end = text.indexOf("\n---", 3);
        if (end < 0) {
            return null;
        }
        String head = text.substring(3, end);
        String body = text.substring(end + 4).trim();

        Skill s = new Skill();
        for (String line : head.split("\n")) {
            int i = line.indexOf(':');
            if (i <= 0) {
                continue;
            }
            String k = line.substring(0, i).trim();
            String v = line.substring(i + 1).trim();
            if ("name".equals(k)) {
                s.name = v;
            } else if ("description".equals(k)) {
                s.description = v;
            } else if ("when".equals(k)) {
                s.when = v;
            }
        }
        if (s.name == null || s.name.isEmpty()) {
            return null;
        }
        s.body = body;
        s.chars = body.length();
        return s;
    }

    public List<Skill> all() {
        return new ArrayList<>(skills.values());
    }

    public Skill get(String name) {
        return name == null ? null : skills.get(name.trim());
    }

    /** 拼进 system prompt 的索引文本 */
    public String indexText() {
        if (skills.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("【可用技能】需要按固定流程处理时，先调 load_skill 加载对应技能再执行：\n");
        for (Skill s : skills.values()) {
            sb.append("- ").append(s.name).append("：").append(s.description);
            if (s.when != null && !s.when.isEmpty()) {
                sb.append("（").append(s.when).append("）");
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
