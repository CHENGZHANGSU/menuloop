package com.menuloop.dto;

import java.time.OffsetDateTime;

/**
 * 用户对外视图（契约 {@code 01} §2.1）。
 *
 * <p><b>绝不包含</b> {@code passwordHash}（A01 / I09）。
 *
 * <p>注册后尚未加入家庭时，{@code familyId} 与 {@code role} 必须<b>显式输出 null</b>
 * （契约 {@code 02} §A），前端路由守卫靠它判断是否跳 /setup。
 * 因此这里<b>不能</b>标 {@code @JsonInclude(NON_NULL)}。
 */
public record UserView(
        String id,
        String username,
        String nickname,
        String email,
        String avatarUrl,
        String familyId,
        String role,
        OffsetDateTime createdAt
) {
}
