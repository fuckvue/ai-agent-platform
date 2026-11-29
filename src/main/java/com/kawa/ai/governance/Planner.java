package com.kawa.ai.governance;

import com.kawa.ai.config.AiProperties;
import com.kawa.ai.llm.ChatModel;
import com.kawa.ai.llm.LlmCompletion;
import com.kawa.ai.llm.LlmMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 任务规划与分解：先让模型把问题拆成 1~N 个步骤，再交给 Agent 按步骤执行。
 *
 * <p>失败或没配模型时返回空列表，Agent 走原来的单轮逻辑，不影响可用性。
 */
@Slf4j
@Component
public class Planner {

    private static final String PROMPT = "你是任务规划器。把用户的问题拆成最多 %d 个可执行步骤，"
            + "每行一个步骤，不要编号、不要解释、不要输出其它内容。如果问题很简单只有一个步骤，就输出一行。";

    private final AiProperties props;
    private final List<ChatModel> models;

    public Planner(AiProperties props, List<ChatModel> models) {
        this.props = props;
        this.models = models;
    }

    public List<String> plan(String question) {
        if (!props.getGovernance().isPlanFirst() || question == null || question.trim().isEmpty()) {
            return Collections.emptyList();
        }
        ChatModel model = firstAvailable();
        if (model == null) {
            return Collections.emptyList();
        }
        int max = Math.max(1, props.getGovernance().getPlanSteps());
        try {
            LlmCompletion c = model.complete(Arrays.asList(
                    LlmMessage.system(String.format(PROMPT, max)),
                    LlmMessage.user(question)), Collections.emptyList());
            List<String> steps = parse(c == null ? null : c.getContent(), max);
            if (!steps.isEmpty()) {
                log.info("任务规划 {} 步: {}", steps.size(), steps);
            }
            return steps;
        } catch (Exception e) {
            log.warn("任务规划失败，退化为单步: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    private ChatModel firstAvailable() {
        for (ChatModel m : models) {
            if (m.available() && !"rule-based-fallback".equals(m.name())) {
                return m;
            }
        }
        return null;
    }

    private static List<String> parse(String content, int max) {
        List<String> out = new ArrayList<>();
        if (content == null) {
            return out;
        }
        for (String line : content.split("\\r?\\n")) {
            String s = line.trim();
            if (s.isEmpty()) {
                continue;
            }
            // 去掉 “1.” “1、” “-” 这类前缀
            s = s.replaceFirst("^\\s*([-*•]|\\d+[.、)])\\s*", "");
            if (s.length() > 2) {
                out.add(s);
            }
            if (out.size() >= max) {
                break;
            }
        }
        return out;
    }
}
