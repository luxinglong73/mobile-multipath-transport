package com.neu.acceleration.controller;

/**
 * Process-wide UI selection of the uplink scheduling experiment.
 * AccController copies this selection into UplinkScheduler before link setup,
 * so changing the UI later can only affect the next session.
 */
public final class ExperimentMethodManager {
    public enum Method {
        LEGACY,
        ETA_WINDOW,
        ROUND_ROBIN,
        MRTT
    }

    private static volatile Method selected = Method.LEGACY;

    private ExperimentMethodManager() {
    }

    public static Method get() {
        return selected;
    }

    public static void set(Method method) {
        selected = method == null ? Method.LEGACY : method;
    }

    public static UplinkScheduler.Algorithm algorithm(Method method) {
        return method == null ? UplinkScheduler.Algorithm.LEGACY
                : UplinkScheduler.Algorithm.valueOf(method.name());
    }

    public static String label(Method method) {
        if (method == Method.ROUND_ROBIN) return "轮询（32包分组）";
        if (method == Method.MRTT) return "mRTT（最小时延）";
        return method == Method.ETA_WINDOW ? "ETA 小窗口调度" : "积压加权策略";
    }
}
