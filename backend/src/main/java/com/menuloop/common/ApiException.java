package com.menuloop.common;

/**
 * 业务异常。
 *
 * <p>由服务层抛出，{@link GlobalExceptionHandler} 统一转换为 {@link ApiResponse}。
 */
public class ApiException extends RuntimeException {

    private final ErrorCode errorCode;

    public ApiException(ErrorCode errorCode) {
        super(errorCode.message());
        this.errorCode = errorCode;
    }

    public ApiException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
