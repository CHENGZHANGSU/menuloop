package com.menuloop.decision.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.menuloop.decision.VoteResult;
import com.menuloop.domain.enums.CycleStatus;
import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.MealType;
import com.menuloop.domain.enums.VetoType;
import com.menuloop.domain.enums.VoteChoice;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 决策模块的响应载体（契约 {@code 02} §E · v1.9.0）。
 *
 * <p><b>字段命名一律 camelCase</b>（契约 {@code 01} §0）。
 * {@code quantity} 类字段仍是十进制字符串（铁律 6），
 * {@code avgScore} 由 {@link VoteResult.Item} 自己挂 {@code ScoreSerializer}。
 */
public final class DecisionViews {

    private DecisionViews() {
    }

    // ==================================================================
    // 周期
    // ==================================================================

    /**
     * 菜单周期（契约 {@code 01} §2.7）。
     *
     * <p>{@code serverTime} <b>必返回</b>：前端倒计时的唯一合法基准
     * （契约 {@code 05} §4；禁止用本地时钟与 {@code deadline} 相减）。
     *
     * <p>{@code candidateRecipeIds} 是 v1.9.0 E-a 的「候选集创建后只读」的显式表达：
     * 前端要换候选只能走 {@code restart}，不存在更新候选的端点。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CycleView(
            String id,
            CycleStatus status,
            LocalDate targetDate,
            MealType mealType,
            List<String> memberIds,
            List<String> candidateRecipeIds,
            OffsetDateTime deadline,
            OffsetDateTime serverTime,
            String restartedToCycleId,
            List<Candidate> candidates) {
    }

    /**
     * 候选菜品精简版（契约 {@code 02} §E {@code GET /api/decisions/{id}}）。
     *
     * <p>{@code ingredients} 供前端<b>本地提示</b>「这道菜含有人过敏的食材」，
     * 但权威判定仍以 {@code results} 的 {@code EXCLUDED_HARD} 为准
     * （前端不得自己算过敏交集，铁律 4）。
     */
    public record Candidate(String recipeId,
                            String name,
                            String imageUrl,
                            List<IngredientLine> ingredients) {
    }

    /** 候选菜品的食材行；只用于展示，不含数量。 */
    public record IngredientLine(String ingredientId, String ingredientName) {
    }

    /** 单周期信封：{@code { "cycle": {...} }}（create / publish 共用）。 */
    public record CycleEnvelope(CycleView cycle) {
    }

    // ==================================================================
    // 投票进度
    // ==================================================================

    /**
     * 投票进度（契约 {@code 02} §E {@code GET /api/decisions/{id}/progress}）。
     *
     * <p>{@code myVotes} 是<b>调用者本人</b>的票（不是全家庭），
     * 供 UI06 回填已选状态；其他成员的票只能通过 {@code results} 看到汇总。
     *
     * <p>{@code deadline} + {@code serverTime} 必须<b>一起</b>返回：
     * 只有两者相减才是合法倒计时。
     */
    public record ProgressView(
            String decisionId,
            CycleStatus status,
            int memberCount,
            int participantCount,
            List<String> votedMembers,
            List<String> notVoted,
            OffsetDateTime deadline,
            OffsetDateTime serverTime,
            List<MyVote> myVotes,
            boolean voted) {
    }

    /** 调用者本人对某道菜的票。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MyVote(String recipeId,
                         VoteChoice choice,
                         VetoType vetoType,
                         FeedbackReason reason) {
    }

    /** {@code POST /api/decisions/{id}/votes} 的信封：{@code { "progress": {...} }}。 */
    public record ProgressEnvelope(ProgressView progress) {
    }

    // ==================================================================
    // 结算 / 确认 / 重新发起
    // ==================================================================

    /** {@code POST /api/decisions/{id}/settle} 的信封：{@code { "cycle": {...}, "results": {...} }}。 */
    public record SettleEnvelope(CycleView cycle, VoteResult results) {
    }

    /** {@code POST /api/decisions/{id}/restart} 的信封。 */
    public record RestartEnvelope(CycleView cycle, String newCycleId) {
    }

    /** {@code POST /api/decisions/{id}/confirm} 的信封。 */
    public record ConfirmEnvelope(MenuView menu, CycleView cycle) {
    }

    // ==================================================================
    // 菜单（E09 产物；形状与契约 02 §F 的 menu 同构）
    // ==================================================================

    /**
     * E09 生成的正式菜单。
     *
     * <p>刻意与 {@code GET /api/menus/current} 的 {@code menu} 同构
     * （{@code id}/{@code targetDate}/{@code meals[].recipeName}），
     * 前端从「确认成功」跳到菜单详情不需要二次转换。
     */
    public record MenuView(
            String id,
            String cycleId,
            LocalDate targetDate,
            MealType mealType,
            List<MealView> meals,
            List<RequiredIngredient> requiredIngredients) {
    }

    /** 餐食行（契约 {@code 01} §2.10）。 */
    public record MealView(
            String id,
            String recipeId,
            String recipeName,
            MealStatus status,
            int expectedDiners,
            String assigneeId) {
    }

    /**
     * 菜单所需食材（按 {@code (ingredientId, unit)} 聚合）。
     *
     * <p>{@code quantity} 是十进制字符串（铁律 6），{@code unit} 用
     * {@code Unit#wire()}（{@code "pc"} 而不是枚举名 {@code "PC"}）。
     */
    public record RequiredIngredient(String ingredientId, String quantity, String unit) {
    }
}
