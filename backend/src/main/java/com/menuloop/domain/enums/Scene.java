package com.menuloop.domain.enums;

/**
 * 推荐场景（契约 {@code 01} §1.17，新增 v1.1）。
 *
 * <p>用于 {@code POST /api/recommendations/generate} 的 {@code scene} 参数加权（{@code 04} §3 ④）。
 *
 * <p><b>未知值处理</b>：降级为 {@link #NORMAL} 并记 warn 日志，<b>不返回 400</b>。
 * 理由：场景只是加权提示，不应因前端多传一个值就阻断 P0 主流程。
 * 见 {@link #fromNullable(String)}。
 */
public enum Scene {
    NORMAL,
    CLEARANCE,
    QUICK,
    GATHERING;

    /**
     * 宽松解析：null / 空白 / 未知值一律降级为 {@link #NORMAL}。
     *
     * <p>调用方若需要记录 warn 日志，请比较返回值与入参是否一致。
     */
    public static Scene fromNullable(String raw) {
        if (raw == null || raw.isBlank()) {
            return NORMAL;
        }
        try {
            return valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return NORMAL;
        }
    }

    /** 判断入参是否为「需要记 warn 的未知值」（null/空白不算）。 */
    public static boolean isUnknown(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            valueOf(raw.trim().toUpperCase());
            return false;
        } catch (IllegalArgumentException ex) {
            return true;
        }
    }
}
