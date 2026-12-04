package com.menuloop.recommend.dto;

import java.time.LocalDate;
import java.util.List;

/** 推荐请求体（契约 {@code 02} §D）。 */
public final class RecommendationRequests {

    private RecommendationRequests() {
    }

    /** POST /api/recommendations/generate。scene 为可选，未知值服务端降级 NORMAL。 */
    public record Generate(
            LocalDate targetDate,
            String mealType,
            List<String> memberIds,
            String scene) {
    }

    /** PUT /api/recommendations/candidates：客户端回传的菜品 ID 列表。 */
    public record Adjust(List<String> recipeIds) {
    }
}
