package com.menuloop.dto;

import java.util.List;
import java.util.Set;

/** 偏好对外视图（契约 {@code 01} §2.3，A06）。 */
public record PreferencesView(
        String memberId,
        Set<String> tasteTags,
        Set<String> favoriteIngredients,
        Set<String> allergies,
        Set<String> longTermAvoids
) {
}
