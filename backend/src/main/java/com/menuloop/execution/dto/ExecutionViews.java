package com.menuloop.execution.dto;

import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.MealType;
import com.menuloop.execution.ExecutionCalcEngine;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 菜单执行模块的响应载体（契约 {@code 02} §F · v1.10.0，需求 F01/F08/F09）。
 *
 * <h3>{@code menu} 是<b>唯一</b>对外形状（v1.10.0 F-j）</h3>
 *
 * <p>此前存在三份不一致的 Meal 形状（{@code 01 §2.10} 有 {@code menuId}+{@code assigneeId}，
 * B 的 {@code MealView} 两个都没有，E 的只有 {@code assigneeId}），
 * 而 B-a 又要求「首页与 §F 同构、前端只有一套类型」—— 三份形状让该裁定落空。
 * F 起统一为下面这一份，{@code menuId} 与 {@code assigneeId} <b>都必须出现</b>。
 *
 * <h3>{@code menuStatus} 是派生字段</h3>
 *
 * <p>取值见 {@link ExecutionCalcEngine.MenuStatus}；<b>不落库、不加实体列</b>
 * （契约 {@code 01} §2.11）。派生量一旦落库就会与 {@code meals} 漂移。
 *
 * <h3>类型</h3>
 *
 * <p>{@code quantity} 用 {@link BigDecimal}（全局序列化成十进制字符串，铁律 6）；
 * {@code unit} 用 {@code Unit#wire()}。
 */
public final class ExecutionViews {

    private ExecutionViews() {
    }

    /** 餐食行（契约 {@code 01} §2.10，v1.10.0 F-j 的唯一形状）。 */
    public record MealRow(
            String id,
            String menuId,
            String recipeId,
            String recipeName,
            MealStatus status,
            int expectedDiners,
            String assigneeId) {
    }

    /**
     * 菜单所需食材（{@code 04} §10 的 {@code required}，按 {@code (ingredientId, dimension)} 聚合）。
     *
     * <p>{@code ingredientName} 是 v1.10.0 新增（F-l）：原型 14/44 屏都要显示食材名，
     * 只给 ID 会让前端拿不到名字又不敢自己查（{@code 12 §7} 禁止前端自行拼装业务数据）。
     */
    public record RequiredIngredient(
            String ingredientId,
            String ingredientName,
            BigDecimal quantity,
            String unit) {
    }

    /** 统一形状的 {@code menu}（契约 {@code 02} §F；字段名用 {@code targetDate} 而非 {@code date}，F-l）。 */
    public record MenuView(
            String id,
            String cycleId,
            LocalDate targetDate,
            MealType mealType,
            ExecutionCalcEngine.MenuStatus menuStatus,
            List<MealRow> meals,
            List<RequiredIngredient> requiredIngredients) {
    }

    /** {@code GET /api/menus/current} / {@code GET /api/menus/{menuId}} 的信封。 */
    public record MenuEnvelope(MenuView menu) {
    }

    /** {@code GET /api/menus/history}（契约 {@code 02} §F b3 补齐的分页体）。 */
    public record MenuPage(List<MenuView> items, int page, int size, long total) {
    }

    /**
     * 周视图（2026-12 新增，Meals 落地页 "This week"）。
     *
     * <p>{@code days[]} 恒为 7 项（不足补 null），每天恒为 3 行
     * （BREAKFAST / LUNCH / DINNER，顺序固定）；无菜单的行 {@code menu} 为 {@code null}，
     * 前端据此显示 "No meal planned"。
     *
     * @param days      7 天，按日期升序
     * @param startDate 起始日期（含）
     * @param endDate   结束日期（含，= start+6）
     */
    public record WeekView(LocalDate startDate, LocalDate endDate, List<WeekDay> days) {

        /** 一天的三餐行。 */
        public record WeekDay(LocalDate date, List<WeekMeal> meals) {
        }

        /**
         * 一餐行。有已确认菜单时 {@code menu != null}；
         * {@code voting} 是该菜单关联周期处于进行中投票时的入口信息，否则为 {@code null}。
         */
        public record WeekMeal(MealType mealType, MenuView menu, VotingInfo voting) {
        }

        /**
         * "Vote >" 箭头的目标。{@code deadline} 与 {@code voted} 语义与首页
         * B-b / PendingVote 相同：倒计时只信服务器时间，{@code voted} 是调用者的状态。
         */
        public record VotingInfo(String decisionId, OffsetDateTime deadline, boolean voted) {
        }
    }

    /**
     * 一条实际扣减（{@code inventoryUpdates[]}）。
     *
     * <p>{@code deducted} 由「同事务内的前快照 − C 的返回值」得到（{@code 04} §13.3 F-n），
     * 并<b>换算回调用方传入的单位</b>：否则「扣了 0.5」与「需 500」并排渲染，
     * 用户会以为数据错了（{@code 04} §10.1 ③ 的同一口径）。
     */
    public record InventoryUpdate(
            String batchId,
            String ingredientId,
            BigDecimal deducted,
            BigDecimal remaining) {
    }

    /**
     * 消耗量对外形状（{@code consumptions[]}）。
     *
     * <p><b>{@code unit} 必须是 {@link String} 而不是 {@code Unit} 枚举</b>：
     * 枚举会被序列化成 {@code "PC"}/{@code "KG"}，而契约要求 {@code "pc"}/{@code "kg"}
     * （{@code Unit#wire()}，见 {@code 01} §0 与 {@code 02} §F 示例）。
     * 这个坑是本模块的 HTTP 测试抓到的（{@code "PC" != "pc"}），不是凭空加的类型。
     */
    public record ConsumptionView(
            String ingredientId,
            String ingredientName,
            BigDecimal quantity,
            String unit) {

        /** 从纯计算层的结果转视图，{@code unit} 一律走 {@code wire()}。 */
        public static ConsumptionView of(ExecutionCalcEngine.Consumption consumption) {
            if (consumption == null) {
                return null;
            }
            return new ConsumptionView(
                    consumption.ingredientId(),
                    consumption.ingredientName(),
                    consumption.quantity(),
                    consumption.unit() == null ? null : consumption.unit().wire());
        }
    }

    /**
     * {@code POST /api/meals/{id}/complete} 的响应。
     *
     * @param consumptions     <b>实际采用的量</b>（省略时按配方推导，§11.1）。
     *                         前端据此展示，不得自己再算（铁律 4）
     * @param inventoryUpdates 逐批扣减明细；{@code deducted} 由「前快照 − C 的返回值」得到
     *                         （{@code 04} §13.3 F-n）
     */
    public record CompleteEnvelope(
            MealRow meal,
            List<ConsumptionView> consumptions,
            List<InventoryUpdate> inventoryUpdates) {
    }

    /**
     * {@code POST /api/meals/{id}/cancel} 的响应。
     *
     * <p>{@code inventoryUpdates} <b>恒为空数组</b>（不是 null）：取消不扣库存
     * （规则「餐食取消」），返回空数组让前端能直接渲染「没有库存变更」。
     */
    public record CancelEnvelope(MealRow meal, List<InventoryUpdate> inventoryUpdates) {
    }

    /** {@code POST /api/tasks/{mealId}/claim} 的响应。 */
    public record ClaimEnvelope(MealRow meal) {
    }
}
