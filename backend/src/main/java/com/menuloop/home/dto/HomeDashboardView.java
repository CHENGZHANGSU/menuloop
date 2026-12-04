package com.menuloop.home.dto;

import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.MealType;
import com.menuloop.domain.enums.StorageStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 首页聚合视图（契约 {@code 02} §B · v1.6.0，需求 B01–B04）。
 *
 * <pre>
 * {
 *   "currentMenu": { id, cycleId, targetDate, mealType,
 *                    meals: [{ id, recipeId, recipeName, status, expectedDiners }],
 *                    requiredIngredients: [{ ingredientId, quantity, unit }] },
 *   "expiringIngredients": [{ batchId, ingredientName, quantity, unit,
 *                             expiryDate, remainingDays, storageStatus }],
 *   "todo": { pendingVotes, pendingPurchases, pendingFeedbacks },
 *   "pendingVote": { decisionId, deadline, voted } | null,
 *   "serverTime": "..."
 * }
 * </pre>
 *
 * <h3>三条 v1.6.0 裁定的落地位置</h3>
 *
 * <ul>
 *   <li><b>B-a</b>：{@link CurrentMenu} <b>与 §F {@code GET /api/menus/current} 的 {@code menu} 同构</b>
 *       （{@code id}/{@code targetDate}/{@code meals[].recipeName}），
 *       不是旧示例里的 {@code {menuId,date,recipes[].name}}。前端因此只有一套类型，
 *       从首页点进菜单详情不需要二次转换。</li>
 *   <li><b>B-b</b>：顶层 {@link #serverTime()} 是<b>倒计时的唯一合法基准</b>
 *       （{@code 05} §4 要求、{@code 12} §7 禁止用本地时钟）。
 *       与 {@code GET /decisions/{id}/progress} 同口径：{@link OffsetDateTime} 的 ISO-8601 带偏移量形式。</li>
 *   <li><b>B-c</b>：{@link ExpiringIngredient} 集合<b>包含 {@code EXPIRED}</b> 且排在最前，
 *       {@code remainingDays} 允许为负数（<b>不截断到 0</b>，前端据此区分「今天到期」与「昨天就坏了」）。</li>
 * </ul>
 *
 * <h3>类型约定（铁律 5 / 契约 {@code 03}）</h3>
 *
 * <ul>
 *   <li>{@code quantity} 用 {@link BigDecimal}：全局 {@code JacksonConfig} 会序列化成
 *       <b>十进制字符串</b>（{@code "500"}），前端只展示/回传，不得 {@code parseFloat} 后运算。</li>
 *   <li>{@code remainingDays} 用 {@code long}：这是<b>天数字段</b>，本来就是 JSON number。</li>
 *   <li>{@code unit} 用 {@code String} 而不是 {@code Unit} 枚举：枚举会输出 {@code "PC"}，
 *       而契约要求 {@code pc}/{@code g}/{@code ml}/{@code L}（{@code Unit#wire()}）。</li>
 *   <li>本接口<b>没有</b> {@code avgScore}/{@code matchScore}/{@code rate} 字段，
 *       因此不需要 {@code ScoreSerializer}；将来若加，必须走它（全局注册会破坏数量字段）。</li>
 * </ul>
 */
public record HomeDashboardView(
        CurrentMenu currentMenu,
        List<ExpiringIngredient> expiringIngredients,
        Todo todo,
        PendingVote pendingVote,
        OffsetDateTime serverTime
) {

    /**
     * 当前已确认菜单（B01）。无已确认菜单时为 {@code null} —— 必须<b>显式输出 null</b>，
     * 前端靠 {@code currentMenu === null} 渲染 EmptyState（{@code application.yml} 刻意
     * 没有全局 {@code non_null}，所以这里不会被吞掉）。
     */
    public record CurrentMenu(
            String id,
            String cycleId,
            LocalDate targetDate,
            MealType mealType,
            List<MealView> meals,
            List<RequiredIngredient> requiredIngredients
    ) {
    }

    /** 餐食行（契约 {@code 01} §2.10）。 */
    public record MealView(
            String id,
            String recipeId,
            String recipeName,
            MealStatus status,
            int expectedDiners
    ) {
    }

    /**
     * 菜单所需食材（按 {@code (ingredientId, unit)} 聚合后的总量）。
     *
     * <p><b>不乘 {@code expectedDiners}</b>：{@code 04} §10 的 {@code required} 直接求和，
     * 用餐人数仅作展示（契约 v1.5.0 裁定 #13）。擅自相乘会让采购量与用量翻倍。
     */
    public record RequiredIngredient(
            String ingredientId,
            BigDecimal quantity,
            String unit
    ) {
    }

    /**
     * 临期/过期批次（B02）。
     *
     * @param remainingDays 由 {@code ExpiryCalculator.remainingDays()} 计算；<b>已过期为负数</b>
     * @param storageStatus 由 {@code ExpiryCalculator.statusOf()} 计算，只可能是
     *                      {@code EXPIRED} 或 {@code NEAR_EXPIRY}（B-c）
     */
    public record ExpiringIngredient(
            String batchId,
            String ingredientName,
            BigDecimal quantity,
            String unit,
            LocalDate expiryDate,
            long remainingDays,
            StorageStatus storageStatus
    ) {
    }

    /**
     * 家庭待办计数（B03）。三项<b>各自独立</b>：任一来源模块（C/E/F/G）缺席时该项为 {@code 0}
     * 且不阻塞其余字段（契约 {@code 02} §B「降级语义」）。
     *
     * <p>全部是<b>服务端计数</b>，前端只渲染不重算（铁律 4）。
     */
    public record Todo(
            long pendingVotes,
            long pendingPurchases,
            long pendingFeedbacks
    ) {
    }

    /**
     * 待投票提示。家庭当前 {@code VOTING} 且<b>调用者未投票</b>时为对象，否则 {@code null}。
     *
     * @param decisionId 周期 ID（契约沿用 {@code decisionId} 命名，与 {@code /decisions/{id}} 对齐）
     * @param deadline   投票截止时刻（ISO-8601 带偏移量）；与 {@link HomeDashboardView#serverTime()}
     *                   相减才是合法倒计时
     * @param voted      该成员的投票状态，<b>不是</b>全局状态
     */
    public record PendingVote(
            String decisionId,
            OffsetDateTime deadline,
            boolean voted
    ) {
    }
}
