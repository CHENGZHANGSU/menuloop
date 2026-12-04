package com.menuloop.execution;

import com.menuloop.domain.enums.MealStatus;
import com.menuloop.domain.enums.Unit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 餐食执行的纯计算单测（契约 {@code 04} §11.1 / §17）。
 *
 * <p>断言直接打在生产类 {@link ExecutionCalcEngine} 上，测试里没有副本（契约 {@code 15} §2.1）。
 * 每条用例的 Javadoc 写明「改哪一行会让它变红」。
 */
class ExecutionCalcEngineTest {

    private static ExecutionCalcEngine.Consumption consumption(String id, String qty, Unit unit) {
        return new ExecutionCalcEngine.Consumption(id, null, new BigDecimal(qty), unit);
    }

    private static ExecutionCalcEngine.RecipeLine line(String id, String qty, Unit unit) {
        return new ExecutionCalcEngine.RecipeLine(id, new BigDecimal(qty), unit);
    }

    // ==================================================================
    // 04 §11.1 · resolveConsumptions
    // ==================================================================

    /**
     * {@code 04 §11.1}（v1.10.0 F-b）：显式给了就用它，<b>不</b>去乘或归一。
     *
     * <p><b>改哪一行会变红</b>：把 {@code if (provided != null && !provided.isEmpty())}
     * 的提前返回删掉（总是走配方推导），本条 {@code quantity} 会变成 {@code 200}（配方量）
     * 而不是 {@code 3}。
     */
    @Test
    @DisplayName("§11.1：显式 consumptions 优先于配方推导")
    void providedConsumptionsWin() {
        List<ExecutionCalcEngine.Consumption> result = ExecutionCalcEngine.resolveConsumptions(
                List.of(consumption("i_egg", "3", Unit.PC)),
                List.of(line("i_egg", "200", Unit.G)));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).ingredientId()).isEqualTo("i_egg");
        assertThat(result.get(0).quantity()).isEqualByComparingTo("3");
        assertThat(result.get(0).unit()).isEqualTo(Unit.PC);
    }

    /**
     * {@code 04 §11.1}：省略 → 按配方推导，<b>不乘 {@code expectedDiners}</b>。
     *
     * <p>这是 v1.5.0 裁定 #13 的落点：若相乘，「配方要 200 g」会因为「3 人吃」变成 600 g，
     * 一次普通晚餐就能把库存扣穿，而且<b>不会有任何报错</b>。
     *
     * <p>本方法<b>不接收人数参数</b>，因此这条不变式是结构性保证；
     * 下面的断言锁定「推导结果的量 == 配方量」。
     *
     * <p><b>改哪一行会变红</b>：把 {@code line.quantity()} 改成
     * {@code line.quantity().multiply(...)}（任何乘数），{@code 200} 的断言即红。
     */
    @Test
    @DisplayName("§11.1：省略 consumptions 时按配方量推导，不乘用餐人数")
    void omittedConsumptionsDerivedFromRecipeWithoutDinersMultiplier() {
        List<ExecutionCalcEngine.Consumption> result = ExecutionCalcEngine.resolveConsumptions(
                null,
                List.of(line("i_tomato", "200", Unit.G), line("i_egg", "3", Unit.PC)));

        assertThat(result).hasSize(2);
        assertThat(result.get(0).ingredientId()).isEqualTo("i_tomato");
        assertThat(result.get(0).quantity())
                .as("必须是配方原始量 200，不能因为 3 人吃变成 600")
                .isEqualByComparingTo("200");
        assertThat(result.get(1).quantity()).isEqualByComparingTo("3");
    }

    /** 空数组等价于省略（契约 {@code 02 §F}：「省略/空数组 → 按配方推导」）。 */
    @Test
    @DisplayName("§11.1：consumptions 为空数组时同样走推导")
    void emptyConsumptionsFallBackToRecipe() {
        List<ExecutionCalcEngine.Consumption> result = ExecutionCalcEngine.resolveConsumptions(
                List.of(),
                List.of(line("i_rice", "300", Unit.G)));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).quantity()).isEqualByComparingTo("300");
    }

    /** 两者都空 → 空列表（完成餐食但不扣库存，不得 NPE）。 */
    @Test
    @DisplayName("§11.1：无提供的量且配方为空 → 空列表（不抛 NPE）")
    void bothEmptyReturnsEmptyList() {
        assertThat(ExecutionCalcEngine.resolveConsumptions(null, null)).isEmpty();
        assertThat(ExecutionCalcEngine.resolveConsumptions(null, List.of())).isEmpty();
        assertThat(ExecutionCalcEngine.resolveConsumptions(List.of(), List.of())).isEmpty();
    }

    // ==================================================================
    // 04 §17 · menuStatus
    // ==================================================================

    /**
     * {@code 04 §17}：全 {@code PENDING} → {@code PENDING}。
     *
     * <p><b>改哪一行会变红</b>：删掉 {@code if (allPending) return PENDING;}，
     * 会落到 {@code IN_PROGRESS}，断言红。
     */
    @Test
    @DisplayName("§17：全部 PENDING → PENDING")
    void allPendingIsPending() {
        assertThat(ExecutionCalcEngine.menuStatus(
                List.of(MealStatus.PENDING, MealStatus.PENDING)))
                .isEqualTo(ExecutionCalcEngine.MenuStatus.PENDING);
    }

    /** {@code 04 §17}：全 {@code COMPLETED} → {@code COMPLETED}。 */
    @Test
    @DisplayName("§17：全部 COMPLETED → COMPLETED")
    void allCompletedIsCompleted() {
        assertThat(ExecutionCalcEngine.menuStatus(
                List.of(MealStatus.COMPLETED, MealStatus.COMPLETED)))
                .isEqualTo(ExecutionCalcEngine.MenuStatus.COMPLETED);
    }

    /** {@code 04 §17}：全 {@code CANCELLED} → {@code CANCELLED}。 */
    @Test
    @DisplayName("§17：全部 CANCELLED → CANCELLED")
    void allCancelledIsCancelled() {
        assertThat(ExecutionCalcEngine.menuStatus(
                List.of(MealStatus.CANCELLED, MealStatus.CANCELLED)))
                .isEqualTo(ExecutionCalcEngine.MenuStatus.CANCELLED);
    }

    /**
     * {@code 04 §17}：完成与取消混合 → {@code PARTIAL}（因为已无待办）。
     *
     * <p><b>为什么不能和 {@code IN_PROGRESS} 合并</b>：前者已经没有待办
     * （用户不需要再做什么），后者还有待办。合并会让 UI09 对一个已收尾的菜单
     * 一直显示「去完成」。
     *
     * <p><b>改哪一行会变红</b>：删掉 {@code if (!hasPending) return PARTIAL;}
     * 会落到 {@code IN_PROGRESS}，断言红。
     */
    @Test
    @DisplayName("§17：COMPLETED + CANCELLED 混合 → PARTIAL（已无待办）")
    void mixedFinishedIsPartial() {
        assertThat(ExecutionCalcEngine.menuStatus(
                List.of(MealStatus.COMPLETED, MealStatus.CANCELLED)))
                .isEqualTo(ExecutionCalcEngine.MenuStatus.PARTIAL);
    }

    /**
     * {@code 04 §17}：仍有 {@code PENDING} → {@code IN_PROGRESS}（还有待办）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code hasPending} 的判定从
     * {@code actual == PENDING} 改成 {@code actual != COMPLETED}，本用例仍过；
     * 但若把最后的 {@code return IN_PROGRESS} 改成 {@code PARTIAL}，
     * 两条 {@code IN_PROGRESS} 断言都会红。
     */
    @Test
    @DisplayName("§17：部分完成但仍有 PENDING → IN_PROGRESS")
    void partiallyDoneWithPendingIsInProgress() {
        assertThat(ExecutionCalcEngine.menuStatus(
                List.of(MealStatus.COMPLETED, MealStatus.PENDING)))
                .isEqualTo(ExecutionCalcEngine.MenuStatus.IN_PROGRESS);
        assertThat(ExecutionCalcEngine.menuStatus(
                List.of(MealStatus.COMPLETED, MealStatus.CANCELLED, MealStatus.PENDING)))
                .as("只要还有一个待做，就不是 PARTIAL")
                .isEqualTo(ExecutionCalcEngine.MenuStatus.IN_PROGRESS);
        assertThat(ExecutionCalcEngine.menuStatus(
                List.of(MealStatus.CANCELLED, MealStatus.PENDING)))
                .isEqualTo(ExecutionCalcEngine.MenuStatus.IN_PROGRESS);
    }

    /**
     * {@code 04 §17}：空菜单 → {@code COMPLETED}（空菜单视为无待办）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code if (meals == null || meals.isEmpty()) return COMPLETED;}
     * 改成 {@code return PENDING}，断言红。
     */
    @Test
    @DisplayName("§17：空菜单 → COMPLETED（无待办）")
    void emptyMenuIsCompleted() {
        assertThat(ExecutionCalcEngine.menuStatus(List.of()))
                .isEqualTo(ExecutionCalcEngine.MenuStatus.COMPLETED);
        assertThat(ExecutionCalcEngine.menuStatus(null))
                .isEqualTo(ExecutionCalcEngine.MenuStatus.COMPLETED);
    }
}
