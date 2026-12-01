package com.menuloop.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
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
     * 请求体无法解析（JSON 语法错误、类型不匹配、缺 body）。
     *
     * <p>必须单独处理：这是<b>客户端</b>的问题（契约把 400 段定义为「参数校验失败」），
     * 若落到兜底分支会返回 50001 内部错误，既误导前端「重试」，
     * 也会把正常的参数错误计入服务端 5xx 监控。
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        log.debug("Malformed request body: {}", ex.getMessage());
        return ResponseEntity.status(400)
                .body(ApiResponse.error(ErrorCode.INVALID_PARAMETERS.code(),
                        "Malformed request body"));
    }

    /**
     * 缺少必填请求参数 / 参数类型不匹配（路径变量、query）。
     *
     * <p>同样属于 400 段。契约 {@code 03} 的校验表覆盖这些字段，
     * 但契约没有为「路径参数类型错误」单列错误码，复用 {@code 40001} 通用参数错误。
     */
    @ExceptionHandler({MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiResponse<Void>> handleBadParameter(Exception ex) {
        log.debug("Bad request parameter: {}", ex.getMessage());
        return ResponseEntity.status(400)
                .body(ApiResponse.error(ErrorCode.INVALID_PARAMETERS.code(),
                        ErrorCode.INVALID_PARAMETERS.message()));
    }

    /**
     * 不支持的 HTTP 方法（如对只读接口发 PUT）。
     *
     * <p>契约无对应业务码；返回 405 而不是落到 500，避免把客户端错误算作服务端故障。
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(405)
                .body(ApiResponse.error(ErrorCode.INVALID_PARAMETERS.code(),
                        "HTTP method not supported"));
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

    /**
     * 乐观锁并发冲突（{@code @Version}，I10）。
     *
     * <p>两个成员同时改同一周期/库存时会触发。返回 409 让前端提示重试，
     * 而不是 500 —— 这是可预期的并发场景，不是服务端故障。
     * 契约的 409 段为「状态冲突」，{@code 40901 Duplicate submission} 语义最接近。
     */
    @ExceptionHandler(org.springframework.dao.OptimisticLockingFailureException.class)
    public ResponseEntity<ApiResponse<Void>> handleOptimisticLock(
            org.springframework.dao.OptimisticLockingFailureException ex) {
        log.warn("Optimistic lock conflict: {}", ex.getMessage());
        return ResponseEntity.status(409)
                .body(ApiResponse.error(ErrorCode.DUPLICATE_SUBMISSION.code(),
                        "Concurrent modification, please retry"));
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
