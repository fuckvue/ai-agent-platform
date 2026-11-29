package com.kawa.ai.domain;

import com.kawa.ai.config.AiProperties;
import org.springframework.stereotype.Component;

/**
 * 当前领域（运行时可变，静态持有，省去各处注入）。
 *
 * <p>领域决定三件事：挂哪些工具、启哪些检索源、用哪套人设。
 * 启动时取配置值，之后可通过 <code>POST /ai/domain</code> 热切换，不用重启。
 */
@Component
public class DomainRuntime {

    public static final String OTA = "ota";
    public static final String TRIP = "trip";
    public static final String DOC = "doc";
    public static final String TRAVEL = "travel";

    private static volatile String current = OTA;

    public DomainRuntime(AiProperties props) {
        current = normalize(props.getDomain());
    }

    public static String get() {
        return current;
    }

    public static void set(String d) {
        current = normalize(d);
    }

    public static String normalize(String d) {
        if (d == null || d.trim().isEmpty()) {
            return OTA;
        }
        return d.trim().toLowerCase();
    }

    public static boolean isKnown(String d) {
        String v = normalize(d);
        return OTA.equals(v) || TRIP.equals(v) || DOC.equals(v) || TRAVEL.equals(v);
    }
}
