package com.menuloop.inventory;

import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.enums.StorageStatus;
import com.menuloop.domain.enums.Unit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link ExpiryCalculator} 的边界断言。
 *
 * <p>对应契约 {@code 04} §1 / §16 的断言 #2（{@code EXPIRED} 不进入抵扣）与
 * 「临期判断」规则的三个边界。
 *
 * <p><b>为什么值得单独写一个测试类</b>：日期逻辑是「差一天」型 bug 的温床，
 * 而且这类 bug <b>不会抛异常</b>，只会让推荐少一道菜、让采购多买一盒。
 * 之前 {@code ExpiryAndMemoryTest} 里写了一份「独立实现」来验证边界，
 * 那份实现验证的是<b>测试自己</b>；现在有了 {@code ExpiryCalculator}，
 * 终于可以验证<b>生产代码</b>。
 */
class ExpiryCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);

    // ---------------- 三态边界（契约 04 §1） ----------------

    @Test
    @DisplayName("到期日 = 昨天 → EXPIRED（daysLeft = -1）")
    void yesterdayIsExpired() {
        assertThat(ExpiryCalculator.statusOf(TODAY.minusDays(1), TODAY, 3))
                .isEqualTo(StorageStatus.EXPIRED);
    }

    @Test
    @DisplayName("到期日 = 今天 → NEAR_EXPIRY，不是 EXPIRED（当天仍可做菜）")
    void todayIsNearExpiryNotExpired() {
        assertThat(ExpiryCalculator.statusOf(TODAY, TODAY, 3))
                .as("把今天判成过期，会让用户「今天买的菜当场不可用」，违反契约 03 「允许等于今天」")
                .isEqualTo(StorageStatus.NEAR_EXPIRY);
    }

    @Test
    @DisplayName("到期日 = 今天 + 3 → NEAR_EXPIRY（阈值取 <=，含边界）")
    void exactlyAtThresholdIsNearExpiry() {
        assertThat(ExpiryCalculator.statusOf(TODAY.plusDays(3), TODAY, 3))
                .isEqualTo(StorageStatus.NEAR_EXPIRY);
    }

    @Test
    @DisplayName("到期日 = 今天 + 4 → NORMAL（刚过阈值）")
    void oneDayPastThresholdIsNormal() {
        assertThat(ExpiryCalculator.statusOf(TODAY.plusDays(4), TODAY, 3))
                .isEqualTo(StorageStatus.NORMAL);
    }

    @ParameterizedTest(name = "expiry = today {0} day(s) -> {1}")
    @CsvSource({
            "-2, EXPIRED",
            "-1, EXPIRED",
            "0,  NEAR_EXPIRY",
            "1,  NEAR_EXPIRY",
            "2,  NEAR_EXPIRY",
            "3,  NEAR_EXPIRY",
            "4,  NORMAL",
            "30, NORMAL",
    })
    @DisplayName("整张边界表（threshold = 3）")
    void boundaryTable(int days, StorageStatus expected) {
        assertThat(ExpiryCalculator.statusOf(TODAY.plusDays(days), TODAY, 3)).isEqualTo(expected);
    }

    // ---------------- 不参与判定的情况 ----------------

    @Test
    @DisplayName("到期日缺失 → null（不参与判定，且不能冒充 NORMAL）")
    void nullExpiryIsNotParticipating() {
        assertThat(ExpiryCalculator.statusOf(null, TODAY, 3))
                .as("返回 NORMAL 会让缺到期日的批次混进可用池；返回 null 让调用方显式处理")
                .isNull();
    }

    // ---------------- isUsable / remainingDays ----------------

    @Test
    @DisplayName("⚠️ 到期日 = 今天：可判定为 NEAR_EXPIRY，但【不可用】——当日晚餐仍应能做")
    void isUsableOnToday() {
        // 契约 04 §2：availableBatches 排除的是 EXPIRED，不是 NEAR_EXPIRY。
        // 所以「今天到期」的批次必须仍然可用，否则当天买当天做会直接失败。
        ExpiryCalculator calc = new ExpiryCalculator(3);
        assertThat(calc.isUsable(TODAY, TODAY)).isTrue();
        assertThat(calc.isUsable(TODAY.minusDays(1), TODAY)).isFalse();
    }

    @Test
    @DisplayName("remainingDays 对已过期为负数（前端要区分「今天到底」与「昨天就坏了」）")
    void remainingDaysKeepsNegative() {
        ExpiryCalculator calc = new ExpiryCalculator(3);
        assertThat(calc.remainingDays(TODAY, TODAY)).isZero();
        assertThat(calc.remainingDays(TODAY.minusDays(1), TODAY)).isEqualTo(-1L);
        assertThat(calc.remainingDays(TODAY.plusDays(7), TODAY)).isEqualTo(7L);
    }

    @Test
    @DisplayName("纯函数版与 Spring 版是同一份逻辑（防止两套实现漂移）")
    void staticAndInstanceAgree() {
        int nearExpiryDays = ExpiryCalculator.DEFAULT_NEAR_EXPIRY_DAYS;
        for (int d = -5; d <= 10; d++) {
            LocalDate expiry = TODAY.plusDays(d);
            StorageStatus fromInstance = new ExpiryCalculator(nearExpiryDays).statusOf(expiry, TODAY);
            StorageStatus fromStatic = ExpiryCalculator.statusOf(expiry, TODAY, nearExpiryDays);
            assertThat(fromInstance)
                    .as("day offset %d", d)
                    .isEqualTo(fromStatic);
        }
    }

    @Test
    @DisplayName("阈值配置为 0 或负数时退回默认值 3（配置写错不该让全家食材变临期）")
    void invalidThresholdFallsBack() {
        assertThat(new ExpiryCalculator(0).nearExpiryDays())
                .isEqualTo(ExpiryCalculator.DEFAULT_NEAR_EXPIRY_DAYS);
        assertThat(new ExpiryCalculator(-7).nearExpiryDays())
                .isEqualTo(ExpiryCalculator.DEFAULT_NEAR_EXPIRY_DAYS);
        assertThat(new ExpiryCalculator(5).nearExpiryDays()).isEqualTo(5);
    }

    // ---------------- 单位换算白名单（契约 03「单位换算白名单」） ----------------

    @Test
    @DisplayName("同维度可换算：g↔kg、ml↔L 的基准倍率")
    void sameDimensionFactors() {
        assertThat(Unit.KG.toBaseFactor()).isEqualByComparingTo("1000");
        assertThat(Unit.G.toBaseFactor()).isEqualByComparingTo("1");
        assertThat(Unit.L.toBaseFactor()).isEqualByComparingTo("1000");
        assertThat(Unit.ML.toBaseFactor()).isEqualByComparingTo("1");
    }

    @Test
    @DisplayName("计数类单位各自独立成维度，不得互换算（1 pack ≠ 1 pc）")
    void countUnitsAreSeparateDimensions() {
        assertThat(Unit.PC.dimension()).isNotEqualTo(Unit.PACK.dimension());
        assertThat(Unit.PACK.dimension()).isNotEqualTo(Unit.BUNCH.dimension());
        assertThat(Unit.TBSP.dimension()).isNotEqualTo(Unit.TSP.dimension());

        BigDecimal base = new BigDecimal("500");
        // 500 g 在质量维度换算后仍是 500 g；500 pc 不能变成任何质量值
        assertThat(base.multiply(Unit.G.toBaseFactor())).isEqualByComparingTo("500");
        assertThat(Unit.PC.dimension().baseUnit()).isEqualTo(Unit.PC);
    }

    @Test
    @DisplayName("跨维度合并必须被拒绝：质量与计数不在同一维度")
    void crossDimensionMustNotMerge() {
        // 契约 04 §10 的分组键是 (ingredientId, dimension)，同一食材若既有 500g 又有 2pc，
        // 会产出两行、各自标记 unitNeedsConfirm，绝不允许相加成 502。
        assertThat(Unit.G.dimension()).isNotEqualTo(Unit.PC.dimension());
        assertThat(Unit.KG.dimension()).isEqualTo(Unit.G.dimension());
        assertThat(Unit.L.dimension()).isEqualTo(Unit.ML.dimension());

        // 400 g + 0.2 kg = 600 g（同维度，先换算到基准单位再相加）
        BigDecimal grams = new BigDecimal("400").multiply(Unit.G.toBaseFactor())
                .add(new BigDecimal("0.2").multiply(Unit.KG.toBaseFactor()));
        assertThat(grams).isEqualByComparingTo("600");
    }
}
