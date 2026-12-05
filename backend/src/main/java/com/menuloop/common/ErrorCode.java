package com.menuloop.common;

/**
 * 业务错误码。
 *
 * <p>与 {@code contracts/03-错误码与校验契约.md} 一一对应。
 * HTTP 状态码由异常处理器依据 {@link #httpStatus} 映射。
 *
 * <p>约定：{@code message} 为英文（需求 I03），可直接展示给用户。
 */
public enum ErrorCode {

    // ---------- 400 参数校验 ----------
    INVALID_PARAMETERS(40001, 400, "Invalid parameters"),
    CREDENTIALS_REQUIRED(40002, 400, "Username and password are required"),
    WEAK_PASSWORD(40003, 400, "Password must be at least 6 characters"),
    INVALID_QUANTITY(40004, 400, "Invalid quantity"),
    INVALID_UNIT(40005, 400, "Invalid unit"),
    EXPIRY_IN_PAST(40006, 400, "Expiry date must be in the future"),
    INVALID_DEADLINE(40007, 400, "Invalid deadline"),
    RESET_PASSWORD_SAME_AS_OLD(40008, 400, "New password must be different from the current password"),
    INVALID_RESET_CODE(40009, 400, "Verification code is invalid or expired"),
    INVALID_USERNAME(40010, 400, "Username must be 3-32 letters, digits or underscore"),
    INVALID_AVATAR(40011, 400, "Avatar must be a JPG or PNG data URL under 200 KB"),

    // ---------- 401 认证 ----------
    AUTHENTICATION_REQUIRED(40101, 401, "Authentication required"),
    INVALID_CREDENTIALS(40102, 401, "Invalid credentials"),
    SESSION_EXPIRED(40103, 401, "Session expired"),

    // ---------- 403 权限 ----------
    FAMILY_ISOLATED(40301, 403, "Forbidden: family data isolated"),
    ADMIN_ONLY(40302, 403, "Forbidden: admin only"),

    // ---------- 404 资源 ----------
    RESOURCE_NOT_FOUND(40401, 404, "Resource not found"),
    INVALID_INVITE_CODE(40402, 404, "Invalid invite code"),

    // ---------- 409 业务冲突 ----------
    DUPLICATE_SUBMISSION(40901, 409, "Duplicate submission"),
    VOTING_DEADLINE_PASSED(40902, 409, "Voting deadline passed"),
    INSUFFICIENT_PARTICIPANTS(40903, 409, "Insufficient participants"),
    NO_VALID_CANDIDATES(40904, 409, "No valid candidates"),
    INSUFFICIENT_STOCK(40905, 409, "Insufficient stock"),
    ALREADY_IN_FAMILY(40910, 409, "You already belong to a family"),
    USERNAME_TAKEN(40913, 409, "This username is already taken"),
    ACTIVE_CYCLE_EXISTS(40911, 409, "Family already has an active cycle"),
    INVITE_CODE_CONFLICT(40912, 409, "This invite code already exists"),
    LAST_ADMIN(40920, 409, "Cannot remove the only admin"),
    SELF_REMOVAL(40921, 409, "Owner cannot remove themselves"),
    FEEDBACK_NOT_ALLOWED(40930, 409, "Feedback is only allowed for completed meals"),
    MEAL_ALREADY_COMPLETED(40931, 409, "Meal already completed"),
    BATCH_UNAVAILABLE(40932, 409, "Batch is expired or discarded"),
    UNIT_CONFIRM_REQUIRED(40933, 409, "Unit conversion not supported, please confirm"),
    RESET_CODE_RESEND_TOO_SOON(42901, 429, "Please wait before requesting another code"),

    // ---------- 422 AI 可降级 ----------
    AI_UNAVAILABLE(42201, 422, "AI service unavailable, fallback applied"),
    AI_VALIDATION_FAILED(42202, 422, "AI output failed validation"),

    // ---------- 500 ----------
    INTERNAL_ERROR(50001, 500, "Internal server error");

    private final int code;
    private final int httpStatus;
    private final String message;

    ErrorCode(int code, int httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public int code() {
        return code;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String message() {
        return message;
    }
}
