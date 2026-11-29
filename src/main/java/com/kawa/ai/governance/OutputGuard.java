package com.kawa.ai.governance;

import com.kawa.ai.config.AiProperties;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 输出护栏：PII 脱敏 + 去掉可能被渲染的脚本标签。
 *
 * <p>注意这里不做 HTML 转义——前端已经有转义，重复做会显示成 &amp;lt;。
 */
@Component
public class OutputGuard {

    private static final Pattern PHONE = Pattern.compile("(?<![\\dA-Za-z])(1[3-9]\\d)(\\d{4})(\\d{4})(?![\\dA-Za-z])");
    private static final Pattern ID_CARD = Pattern.compile("(?<![\\dA-Za-z])(\\d{6})(\\d{8})(\\d{3}[\\dXx])(?![\\dA-Za-z])");
    private static final Pattern EMAIL = Pattern.compile("([A-Za-z0-9._%+-]{2})[A-Za-z0-9._%+-]*(@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
    private static final Pattern SCRIPT = Pattern.compile("(?is)<\\s*(script|iframe|object)[^>]*>.*?<\\s*/\\s*\\1\\s*>");
    private static final Pattern ON_EVENT = Pattern.compile("(?i)\\son\\w+\\s*=\\s*\"[^\"]*\"");

    private final AiProperties props;

    public OutputGuard(AiProperties props) {
        this.props = props;
    }

    public String sanitize(String text) {
        if (text == null || text.isEmpty() || !props.getGovernance().isGuardOutput()) {
            return text;
        }
        String s = SCRIPT.matcher(text).replaceAll(" ");
        s = ON_EVENT.matcher(s).replaceAll("");
        s = PHONE.matcher(s).replaceAll("$1****$3");
        s = ID_CARD.matcher(s).replaceAll("$1********$3");
        s = EMAIL.matcher(s).replaceAll("$1***$2");
        return s;
    }
}
