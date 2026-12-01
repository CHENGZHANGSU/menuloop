package com.menuloop.common;

/**
 * 统一响应信封。
 *
 * <p>契约固定为 {@code { code, message, data }}，见
 * {@code contracts/02-REST-API契约.md}。
 *
 * <p>约定：
 * <ul>
 *   <li>{@code code = 0} 表示成功，其余为业务错误码</li>
 *   <li>{@code message} 一律英文（需求 I03）</li>
 *   <li>前端 axios 拦截器解包 {@code data}，业务层只感知 data</li>
 * </ul>
 *
 * @param <T> 业务数据类型
 */
public record ApiResponse<T>(int code, String message, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "success", data);
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(0, "success", null);
    }

    public static <T> ApiResponse<T> error(int code, String message) {
        return new ApiResponse<>(code, message, null);
    }
}
