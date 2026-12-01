package com.menuloop.dto.request;

/**
 * 注册请求（契约 {@code 02} §A）。
 *
 * <p>校验规则来自契约 {@code 03}：username 3–32 字母数字下划线；password ≥ 6；nickname 1–32。
 * 具体错误码由 Service 判定（40002 缺字段 / 40003 弱密码 / 40001 格式非法），
 * 不直接用 Bean Validation 的默认消息，避免泄漏成非契约文案。
 */
public record RegisterRequest(String username, String password, String nickname) {
}
