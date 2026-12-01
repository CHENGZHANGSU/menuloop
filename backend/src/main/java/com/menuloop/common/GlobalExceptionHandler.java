package com.menuloop.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理器。
 *
 * <p>把异常统一转换为 {@code { code, message, data: null }} 信封，
 * 并映射契约约定的 HTTP 状态码（见 contracts/03）。
 *
 * <p>安全原则：跨家庭访问与资源不存在一律返回 403，
 * 不区分 404，避免通过响应差异枚举他人数据。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 业务异常：按 ErrorCode 映射 HTTP 状态与消息 */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Void>> handleApiException(ApiException ex) {
        ErrorCode ec = ex.errorCode();
        return ResponseEntity.status(ec.httpStatus())
                .body(ApiResponse.error(ec.code(), ex.getMessage()));
    }

    /** 参数校验失败（@Valid） */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .orElse(ErrorCode.INVALID_PARAMETERS.message());
        return ResponseEntity.status(400)
                .body(ApiResponse.error(ErrorCode.INVALID_PARAMETERS.code(), detail));
    }

    /**
     * 静态资源 / 路径不存在。
     *
     * <p>必须单独处理，否则会落到兜底分支被误报为 500：
     * <ul>
     *   <li>{@code /api/**} 下不存在的接口 → 404 JSON</li>
     *   <li>其它路径（前端产物尚未构建时访问 /index.html）→ 404 JSON</li>
     * </ul>
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNoResource(NoResourceFoundException ex) {
        return ResponseEntity.status(404)
                .body(ApiResponse.error(ErrorCode.RESOURCE_NOT_FOUND.code(),
                        ErrorCode.RESOURCE_NOT_FOUND.message()));
    }

    /** 兜底：未预期异常，不向客户端泄漏堆栈 */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return ResponseEntity.status(500)
                .body(ApiResponse.error(ErrorCode.INTERNAL_ERROR.code(),
                        ErrorCode.INTERNAL_ERROR.message()));
    }
}
