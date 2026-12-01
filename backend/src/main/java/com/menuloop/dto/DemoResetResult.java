package com.menuloop.dto;

/**
 * 演示数据重置的响应体（契约 {@code 02} §A：{@code {ok: true}}）。
 *
 * <p>单独定义成 record 而不用 {@code Map}：{@code IdempotencyService} 需要
 * 用 {@code TypeReference} 反序列化响应快照，具名类型比裸 {@code Map} 更可靠
 * （{@code Map} 反序列化后是 {@code LinkedHashMap}，比较与取值都容易出错）。
 */
public record DemoResetResult(boolean ok) {
}
