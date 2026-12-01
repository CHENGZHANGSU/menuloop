package com.menuloop.security;

import com.menuloop.domain.enums.Role;

/**
 * 当前登录主体（一次请求范围内的认证结果）。
 *
 * <p><b>铁律 3</b>：{@code familyId} 一律从登录态解析，禁止信任前端传参。
 * 本类就是「登录态」的唯一载体 —— Controller/Service 只能通过
 * {@link CurrentUserContext} 拿到它，不接受请求体或 query 里的 familyId。
 *
 * <p>{@code familyId} / {@code role} 可能为 {@code null}（已注册但尚未加入家庭），
 * 此时只有 {@code POST /api/families} 与 {@code POST /api/families/join} 可用。
 */
public record CurrentUser(String userId, String familyId, Role role) {

    public boolean hasFamily() {
        return familyId != null && !familyId.isBlank();
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
