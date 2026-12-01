package com.menuloop.dto.request;

/** 登录请求（契约 {@code 02} §A）。 */
public record LoginRequest(String username, String password) {
}
