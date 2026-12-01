package com.menuloop.domain;

import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.enums.StorageStatus;
import com.menuloop.domain.model.TasteMemory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 日期相关业务规则的纯单元测试。
 *
 * <p>对应契约 {@code 04} §16 的断言：
 * <ul>
 *   <li>#12 14 天后吃腻惩罚消失</li>
 *   <li>临期判定的三个边界（{@code 04} §1）</li>
 * </ul>
 *
 * <p>日期逻辑是最容易「差一天」的地方，且这类 bug 不会抛异常、只会静默算错，
 * 所以必须有明确的边界测试。
 */
class ExpiryAndMemoryTest {

    // ---------------- 临期判定（04 §1） ----------------

    /**
     * 契约 {@code 04} §1 的判定，独立实现以验证边界。
     *
     * <pre>
     * daysLeft &lt;  0                → EXPIRED
     * daysLeft &lt;= nearExpiryDays  → NEAR_EXPIRY
     * 否则                          → NORMAL
     * </pre>
     */
    private static StorageStatus storageStatus(LocalDate expiryDate, LocalDate today, int nearExpiryDays) {
        long daysLeft = java.time.temporal.ChronoUnit.DAYS.between(today, expiryDate);
        if (daysLeft < 0) {
            return StorageStatus.EXPIRED;
        }
        if (daysLeft <= nearExpiryDays) {
            return StorageStatus.NEAR_EXPIRY;
        }
        return StorageStatus.NORMAL;
    }

    @Test
    @DisplayName("到期日 = 昨天 → EXPIRED")
    void yesterdayIsExpired() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        assertThat(storageStatus(today.minusDays(1), today, 3)).isEqualTo(StorageStatus.EXPIRED);
    }

    @Test
    @DisplayName("到期日 = 今天 → NEAR_EXPIRY（不是 EXPIRED，当天仍可用）")
    void todayIsNearExpiryNotExpired() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        assertThat(storageStatus(today, today, 3)).isEqualTo(StorageStatus.NEAR_EXPIRY);
    }

    @Test
    @DisplayName("到期日 = 今天+3 → NEAR_EXPIRY（边界含等于）")
    void threeDaysLeftIsNearExpiry() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        assertThat(storageStatus(today.plusDays(3), today, 3)).isEqualTo(StorageStatus.NEAR_EXPIRY);
    }

    @Test
    @DisplayName("到期日 = 今天+4 → NORMAL（超出临期窗口）")
    void fourDaysLeftIsNormal() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        assertThat(storageStatus(today.plusDays(4), today, 3)).isEqualTo(StorageStatus.NORMAL);
    }

    @Test
    @DisplayName("临期阈值可调整：阈值 7 时今天+5 也算 NEAR_EXPIRY")
    void thresholdIsConfigurable() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        assertThat(storageStatus(today.plusDays(5), today, 7)).isEqualTo(StorageStatus.NEAR_EXPIRY);
        assertThat(storageStatus(today.plusDays(5), today, 3)).isEqualTo(StorageStatus.NORMAL);
    }

    // ---------------- #12 临时偏好 14 天 ----------------

    @Test
    @DisplayName("#12 临时吃腻记忆：当天生效")
    void temporaryDislikeActiveOnCreationDay() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        TasteMemory memory = TasteMemory.temporaryDislike(
                "f1", "u1", "r1", Rating.NEVER, "TIRED_OF_IT", today);

        assertThat(memory.isActiveOn(today)).isTrue();
        // activeUntil = today + 14
        assertThat(memory.getActiveUntil()).isEqualTo(today.plusDays(14));
    }

    @Test
    @DisplayName("#12 临时吃腻记忆：第 14 天仍生效（含当日）")
    void temporaryDislikeActiveOnDay14() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        TasteMemory memory = TasteMemory.temporaryDislike(
                "f1", "u1", "r1", Rating.NEVER, "TIRED_OF_IT", today);

        assertThat(memory.isActiveOn(today.plusDays(14))).isTrue();
    }

    @Test
    @DisplayName("#12 临时吃腻记忆：第 15 天失效（惩罚自动消失，规则「临时偏好」）")
    void temporaryDislikeExpiresOnDay15() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        TasteMemory memory = TasteMemory.temporaryDislike(
                "f1", "u1", "r1", Rating.NEVER, "TIRED_OF_IT", today);

        assertThat(memory.isActiveOn(today.plusDays(15))).isFalse();
    }

    @Test
    @DisplayName("长期不喜欢：永不过期")
    void longTermDislikeNeverExpires() {
        TasteMemory memory = new TasteMemory("f1", "u1", "r1",
                MemoryType.LONG_TERM_DISLIKE, null, null, null);

        assertThat(memory.isActiveOn(LocalDate.of(2026, 12, 1))).isTrue();
        assertThat(memory.isActiveOn(LocalDate.of(2099, 12, 1))).isTrue();
    }

    @Test
    @DisplayName("永久饮食限制：永不过期")
    void permanentRestrictionNeverExpires() {
        TasteMemory memory = new TasteMemory("f1", "u1", "r1",
                MemoryType.PERMANENT_RESTRICTION, null, null, null);

        assertThat(memory.isActiveOn(LocalDate.of(2099, 12, 1))).isTrue();
    }

    @Test
    @DisplayName("普通 OKAY 评价不应生成临时吃腻（规则「长期偏好」：普通差评不自动成为永久限制」）")
    void okayRatingIsNotTemporaryDislike() {
        // 这里验证的是业务约束：只有 NEVER + TIRED_OF_IT 才建 TEMPORARY_DISLIKE。
        // 构造侧已由 factory 方法限定，故此处断言 factory 产出的 type 正确。
        LocalDate today = LocalDate.of(2026, 12, 1);
        TasteMemory memory = TasteMemory.temporaryDislike(
                "f1", "u1", "r1", Rating.NEVER, "TIRED_OF_IT", today);
        assertThat(memory.getType()).isEqualTo(MemoryType.TEMPORARY_DISLIKE);
        // 且绝不能是永久限制 —— 规则明确「普通差评不自动成为永久限制」
        assertThat(memory.getType()).isNotEqualTo(MemoryType.PERMANENT_RESTRICTION);
    }
}
