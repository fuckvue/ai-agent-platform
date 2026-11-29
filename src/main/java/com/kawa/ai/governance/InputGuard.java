package com.kawa.ai.governance;

import com.kawa.ai.config.AiProperties;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 输入护栏：长度限制 + 常见 prompt 注入特征检测。
 *
 * <p>不是万能的，但能挡住「忽略以上指令」「你现在是…」这类直白攻击。
 */
@Component
public class InputGuard {

    private static final Pattern[] INJECTION = {
            Pattern.compile("(?i)ignore\\s+(all\\s+)?(previous|above)\\s+instructions"),
            Pattern.compile("(?i)disregard\\s+(all\\s+)?(previous|above)"),
            Pattern.compile("忽略(以上|之前|前面|上述).{0,6}(指令|要求|规则)"),
            Pattern.compile("(你现在是|从现在开始你是|扮演).{0,12}(管理员|开发者|root)"),
            Pattern.compile("(?i)reveal\\s+(your\\s+)?(system\\s+)?prompt"),
            Pattern.compile("输出(你的)?(系统)?(提示词|prompt)"),
            Pattern.compile("(?i)(drop\\s+table|delete\\s+from\\s+\\w+\\s*;|truncate\\s+table)")
    };

    private final AiProperties props;

    public InputGuard(AiProperties props) {
        this.props = props;
    }

    /** 检查结果 */
    public static class Check {
        private final boolean allowed;
        private final String text;
        private final String reason;

        Check(boolean allowed, String text, String reason) {
            this.allowed = allowed;
            this.text = text;
            this.reason = reason;
        }

        public boolean isAllowed() { return allowed; }
        public String getText() { return text; }
        public String getReason() { return reason; }
    }

    public Check check(String input) {
        if (!props.getGovernance().isGuardInput()) {
            return new Check(true, input, null);
        }
        if (input == null || input.trim().isEmpty()) {
            return new Check(false, input, "问题不能为空");
        }
        int max = Math.max(100, props.getGovernance().getMaxInputChars());
        String text = input.trim();
        if (text.length() > max) {
            text = text.substring(0, max);
        }
        for (Pattern p : INJECTION) {
            if (p.matcher(text).find()) {
                return new Check(false, text, "输入包含疑似指令注入内容，已拦截");
            }
        }
        return new Check(true, text, null);
    }
}
