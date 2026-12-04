package com.menuloop.feedback.dto;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 反馈读视图 DTO（契约 {@code 02} §G · v1.11.0，需求 G01–G10）。
 *
 * <p>所有视图都是 record（不可变），可以直接作为 {@code IdempotencyService}
 * 的快照 DTO —— 不快照 JPA 实体（14 §8.1 #17）。
 */
public final class FeedbackViews {

    private FeedbackViews() {
    }

    /**
     * 统一 feedback 形状：字段名固定 {@code feedbackId}（不是 id），
     * {@code at} = 服务端 {@code createdAt}，{@code updatedAt} = 最后修改时间。
     */
    public record Feedback(
            String feedbackId,
            String familyId,
            String mealId,
            String recipeId,
            String recipeName,
            String memberId,
            String rating,
            String reason,
            String note,
            OffsetDateTime at,
            OffsetDateTime updatedAt) {
    }

    /** POST/PUT 响应信封。 */
    public record FeedbackEnvelope(Feedback feedback) {
    }

    /** DELETE 响应信封（幂等：重复调用也返回 ok=true）。 */
    public record Ok(boolean ok) {
    }

    /** GET /feedback/member/{memberId} 响应信封。 */
    public record MemberItems(List<Feedback> items) {
    }

    /** GET /feedback/family/preferences 的 commonLikes 行。 */
    public record CommonLike(String recipeId, long loveCount) {
    }

    /** GET /feedback/family/preferences 的 disputed 行（detail 由服务端拼好）。 */
    public record Disputed(String recipeId, String detail) {
    }

    /** G-i：当前生效的 TEMPORARY_DISLIKE（"Taking a break → Until Dec 15"）。 */
    public record TakingABreak(String recipeId, String recipeName, String memberId,
                               String memberName, String reason, String until) {
    }

    /** GET /feedback/family/preferences 响应信封。 */
    public record FamilyPreferences(List<CommonLike> commonLikes, List<Disputed> disputed,
                                    List<TakingABreak> takingABreak) {
    }

    /** GET /feedback/hints/{recipeId} 的单条提示（memberName 服务端批量取）。 */
    public record Hint(String memberId, String memberName, String rating, String reason,
                       String note, OffsetDateTime at) {
    }

    /** GET /feedback/hints/{recipeId} 响应信封。 */
    public record Hints(List<Hint> hints) {
    }

    /** GET /feedback/visualization 的成员行。 */
    public record Member(String memberId, String name) {
    }

    /** GET /feedback/visualization 的菜品行。 */
    public record Recipe(String recipeId, String name) {
    }

    /** 矩阵单元格：只含有评价的格子，未评价不输出 null 占位。 */
    public record Cell(String memberId, String recipeId, String rating, String reason,
                       OffsetDateTime at) {
    }

    /** GET /feedback/visualization 响应信封。 */
    public record Visualization(List<Member> members, List<Recipe> recipes, List<Cell> matrix) {
    }

    /** POST /api/ai/taste-summary 响应信封（source = RULES | AI）。 */
    public record TasteSummary(String summary, String source) {
    }
}
