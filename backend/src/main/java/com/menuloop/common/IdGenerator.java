package com.menuloop.common;

import java.security.SecureRandom;
import java.time.Instant;

/**
 * ID 生成器：前缀 + ULID（Crockford Base32，26 字符）。
 *
 * <p>为什么用 ULID 而不是自增数字：
 * <ul>
 *   <li>契约 {@code 01} §0 要求 ID 为<b>不透明字符串</b>，前端禁止解析 —— 自增数字会被猜</li>
 *   <li>ULID 前 48 位是毫秒时间戳，天然按时间有序，作为主键索引友好</li>
 *   <li>无需数据库序列，H2 与 PostgreSQL 行为一致</li>
 * </ul>
 *
 * <p>生成结果形如 {@code u_01JG8ZK3M4N5P6Q7R8S9T0V1W2}，前缀仅用于调试可读性。
 * 前端一律当不透明字符串处理，不得解析前缀或时间戳。
 */
public final class IdGenerator {

    /** Crockford Base32：去掉了易混淆的 I、L、O、U。 */
    private static final char[] ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();

    /** ULID 时间戳段长度：48 位 / 5 位每字符 = 10 字符。 */
    private static final int TIME_CHARS = 10;

    /** ULID 随机段长度：80 位 / 5 位每字符 = 16 字符。 */
    private static final int RANDOM_CHARS = 16;

    private static final SecureRandom RANDOM = new SecureRandom();

    private IdGenerator() {
    }

    /**
     * 生成带前缀的 ID。
     *
     * @param prefix 业务前缀（如 {@code "u"}、{@code "f"}、{@code "b"}）
     */
    public static String next(String prefix) {
        String ulid = ulid();
        return (prefix == null || prefix.isBlank()) ? ulid : prefix + "_" + ulid;
    }

    /** 生成裸 ULID（26 字符）。 */
    public static String ulid() {
        char[] out = new char[26];

        // ---- 前 10 字符：48 位毫秒时间戳，高位在前 ----
        long time = Instant.now().toEpochMilli();
        for (int i = TIME_CHARS - 1; i >= 0; i--) {
            out[i] = ALPHABET[(int) (time & 0x1F)];
            time >>>= 5;
        }

        // ---- 后 16 字符：80 位密码学随机，高位在前 ----
        // 逐字符直接取 5 位随机，避免拼 long 时的符号位与位宽错误。
        for (int i = TIME_CHARS; i < TIME_CHARS + RANDOM_CHARS; i++) {
            out[i] = ALPHABET[RANDOM.nextInt(ALPHABET.length)];
        }

        return new String(out);
    }

    /** 生成 6 位大写家庭邀请码（契约 {@code 01} §2.2，需求 A02）。 */
    public static String inviteCode() {
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
