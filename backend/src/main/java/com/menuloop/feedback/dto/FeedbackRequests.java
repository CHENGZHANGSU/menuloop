package com.menuloop.feedback.dto;

import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.Rating;

/**
 * 反馈写请求 DTO（契约 {@code 02} §G，需求 G01/G02/G08）。
 *
 * <p>铁律 3：{@code familyId}/{@code memberId} 一律由服务端从登录态解析，
 * 请求体<b>不含</b>这两个字段。
 */
public final class FeedbackRequests {

    private FeedbackRequests() {
    }

    /**
     * POST /api/feedback —— 对已完成的餐食评价。
     *
     * @param mealId   餐食 ID（必填，必须属于本家庭且状态 COMPLETED）
     * @param recipeId 菜品 ID（必填，必须属于该餐食）
     * @param rating   三档评分（必填，不可为 null）
     * @param reason   可选原因（可为 null）
     * @param note     可选自定义文本（可为 null，全链路透传）
     */
    public record Create(String mealId, String recipeId, Rating rating,
                         FeedbackReason reason, String note) {
    }

    /**
     * PUT /api/feedback/{feedbackId} —— 修改评价。
     *
     * <p>三个字段全部可选：未出现的字段不更新；显式 {@code null} 表示清空 reason/note，
     * <b>不是解除评价</b>（解除走 DELETE，G-a 裁定）。
     */
    public record Update(Rating rating, FeedbackReason reason, String note) {
    }
}
