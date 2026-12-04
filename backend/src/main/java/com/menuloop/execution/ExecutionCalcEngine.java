package com.menuloop.execution;

import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.Unit;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 餐食执行的<b>纯计算</b>引擎（契约 {@code 04} §11.1 / §17，需求 F08/F09）。
 *
 * <p>与 {@link com.menuloop.shopping.ShoppingCalcEngine} 同样的理由抽成纯静态函数：
 * {@code resolveConsumptions} 与 {@code menuStatus} 都是「写错不报错、只在界面上静默出错」的逻辑，
 * 必须有能直接 import 生产类的单测（契约 {@code 15} §2.1），
 * 而不是在测试里抄一份副本。
 */
public final class ExecutionCalcEngine {

    private ExecutionCalcEngine() {
    }

    /** 派生枚举，<b>只存在于响应，不落库</b>（契约 {@code 01} §2.11 / {@code 04} §17）。 */
    public enum MenuStatus {
        PENDING,
        IN_PROGRESS,
        COMPLETED,
        CANCELLED,
        PARTIAL
    }

    /** 单条消耗量（{@code consumptions[]} 的对外形状，{@code quantity} 是十进制字符串）。 */
    public record Consumption(String ingredientId, String ingredientName, BigDecimal quantity, Unit unit) {
    }

    /** 配方行（推导消耗量的输入）。 */
    public record RecipeLine(String ingredientId, BigDecimal quantity, Unit unit) {
    }

    // ==================================================================
    // §11.1 · consumptions 省略时的服务端推导
    // ==================================================================

    /**
     * 决定本次「完成餐食」实际采用哪些消耗量（契约 {@code 04} §11.1，v1.10.0 F-b）。
     *
     * <pre>
     * IF provided != null AND !provided.isEmpty:  RETURN provided
     * RETURN recipe.ingredients.map(i =&gt; {ingredientId, quantity: i.quantity, unit: i.unit})
     * </pre>
     *
     * <p><b>不乘 {@code expectedDiners}</b>：与 {@code 04} §10 及 v1.5.0 裁定 #13 同一口径。
     * 这就是「配方要 200 g」不会因为「3 人吃」变成 600 g 的原因 —— 若相乘，
     * 一次普通的晚餐就能把库存扣穿，而且<b>不会有任何报错</b>。
     * 本方法刻意<b>不接收人数参数</b>，让这个错误在结构上无法发生。
     *
     * <p>推导结果必须原样出现在响应的 {@code consumptions} 里（前端据此展示，
     * 不得自己再算一遍，铁律 4）。
     *
     * @param provided 调用方显式给出的消耗量；null / 空数组表示省略
     * @param recipe   菜品配方行（调用方负责按 meal.recipeId 查好）
     * @return 实际采用的消耗量；两者都为空时返回空列表（此时调用方应完成餐食但不扣库存）
     */
    public static List<Consumption> resolveConsumptions(List<Consumption> provided,
                                                         List<RecipeLine> recipe) {
        if (provided != null && !provided.isEmpty()) {
            // 调用方显式给了就以它为准，不做任何「顺手归一」
            List<Consumption> normalized = new ArrayList<>(provided.size());
            for (Consumption item : provided) {
                if (item == null || item.ingredientId() == null || item.ingredientId().isBlank()) {
                    continue;
                }
                normalized.add(item);
            }
            if (!normalized.isEmpty()) {
                return List.copyOf(normalized);
            }
        }
        if (recipe == null || recipe.isEmpty()) {
            return List.of();
        }
        List<Consumption> derived = new ArrayList<>(recipe.size());
        for (RecipeLine line : recipe) {
            if (line == null || line.ingredientId() == null || line.quantity() == null
                    || line.unit() == null) {
                continue;
            }
            derived.add(new Consumption(line.ingredientId(), null, line.quantity(), line.unit()));
        }
        return List.copyOf(derived);
    }

    // ==================================================================
    // §17 · menuStatus 派生
    // ==================================================================

    /**
     * 由 {@code meals[].status} 派生菜单状态（契约 {@code 04} §17，v1.10.0 F-f）。
     *
     * <pre>
     * IF meals.isEmpty:                         RETURN COMPLETED   // 空菜单视为无待办
     * IF all PENDING:                           RETURN PENDING
     * IF all COMPLETED:                         RETURN COMPLETED
     * IF all CANCELLED:                         RETURN CANCELLED
     * IF all != PENDING:                        RETURN PARTIAL     // 完成与取消混合
     * RETURN IN_PROGRESS                                           // 部分完成，仍有待做
     * </pre>
     *
     * <p><b>{@code PARTIAL} 与 {@code IN_PROGRESS} 不可合并</b>：前者已经没有待办
     * （用户不需要再做什么），后者还有待办（用户需要继续）。合并会让 UI09
     * 对一个已收尾的菜单一直显示「去完成」。
     *
     * <p><b>{@code Menu} 不加 status 列</b>：派生量一旦落库就会与 {@code meals} 漂移，
     * 而这是本项目已踩过的坑（D 模块的 {@code expiringHitCounts} 缓存）。
     * 因此本方法是唯一来源，B/E 需要同名字段时必须来调它而不是各算一遍。
     */
    public static MenuStatus menuStatus(List<MealStatus> meals) {
        if (meals == null || meals.isEmpty()) {
            // 空菜单 = 没有待办，因此是 COMPLETED 而不是 PENDING
            return MenuStatus.COMPLETED;
        }
        boolean allPending = true;
        boolean allCompleted = true;
        boolean allCancelled = true;
        boolean hasPending = false;

        for (MealStatus status : meals) {
            MealStatus actual = status == null ? MealStatus.PENDING : status;
            if (actual != MealStatus.PENDING) {
                allPending = false;
            } else {
                hasPending = true;
            }
            if (actual != MealStatus.COMPLETED) {
                allCompleted = false;
            }
            if (actual != MealStatus.CANCELLED) {
                allCancelled = false;
            }
        }

        if (allPending) {
            return MenuStatus.PENDING;
        }
        if (allCompleted) {
            return MenuStatus.COMPLETED;
        }
        if (allCancelled) {
            return MenuStatus.CANCELLED;
        }
        if (!hasPending) {
            // 完成与取消的混合：已无待办
            return MenuStatus.PARTIAL;
        }
        return MenuStatus.IN_PROGRESS;
    }
}
