package com.kawa.ai.governance;

import java.util.function.Supplier;

/** Stable downstream write key; only set around the winning approval execution. */
public final class ApprovalExecution {
    private static final ThreadLocal<String> KEY = new ThreadLocal<>();

    private ApprovalExecution() { }

    public static String key() { return KEY.get(); }

    public static <T> T run(String key, Supplier<T> action) {
        String previous = KEY.get();
        KEY.set(key);
        try {
            return action.get();
        } finally {
            if (previous == null) KEY.remove();
            else KEY.set(previous);
        }
    }
}
