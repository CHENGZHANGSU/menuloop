package com.menuloop.dto.request;

import java.util.List;

/**
 * 更新饮食偏好（契约 {@code 02} §A，A06）。
 *
 * <p>{@code allergies} / {@code longTermAvoids} 是<b>硬性过滤输入</b>，
 * 会直接喂给 D05 与 E04（{@code 04} §7 {@code hardForbidden}）。
 */
public record UpdatePreferencesRequest(
        List<String> tasteTags,
        List<String> favoriteIngredients,
        List<String> allergies,
        List<String> longTermAvoids
) {
}
