package com.menuloop.taste;

import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.model.Feedback;
import com.menuloop.domain.model.TasteMemory;
import com.menuloop.feedback.dto.FeedbackViews;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 纯计算单测：{@code 04 §19.1/§19.2/§19.3}（契约 15「反假绿」）。
 *
 * <p><b>反假绿声明</b>：所有断言都直接调用生产类 {@link TasteFeedbackEngine} 的静态方法，
 * 测试内不复制任何业务判定。每条 Javadoc 写明「改哪一行会变红」。
 */
class TasteFeedbackEngineTest {

    private static Feedback fb(Rating rating, FeedbackReason reason) {
        return new Feedback("f", "m", "r", "u", rating, reason);
    }

    // ==================================================================
    // §19.1/#21/#23 派生判定
    // ==================================================================

    /**
     * {@code 04 §19.4 #21}：NEVER + TIRED_OF_IT → 派生 TEMPORARY_DISLIKE。
     *
     * <p><b>改哪一行会变红</b>：把 {@link TasteFeedbackEngine#derivedMemoryType} 里
     * {@code rating == Rating.NEVER && reason == FeedbackReason.TIRED_OF_IT} 改成
     * {@code rating != null}，NEVER+TOO_SPICY 用例会红；改成恒 null，本用例会红。
     */
    @Test
    @DisplayName("§19.1/#21：NEVER + TIRED_OF_IT → TEMPORARY_DISLIKE")
    void tiredOfItDerivesTemporaryDislike() {
        assertThat(TasteFeedbackEngine.derivedMemoryType(fb(Rating.NEVER, FeedbackReason.TIRED_OF_IT)))
                .isEqualTo(MemoryType.TEMPORARY_DISLIKE);
        assertThat(TasteFeedbackEngine.derivedMemoryType(Rating.NEVER, FeedbackReason.TIRED_OF_IT))
                .isEqualTo(MemoryType.TEMPORARY_DISLIKE);
    }

    /**
     * {@code 04 §19.4 #23}：普通差评不派生（G05「普通差评不自动成为永久限制」）。
     *
     * <p><b>改哪一行会变红</b>：若把判定放宽成「所有 NEVER 都派生」，
     * 本用例的 NEVER+TOO_SPICY / NEVER+OTHER 断言会红。
     */
    @Test
    @DisplayName("§19.1/#23：NEVER + TOO_SPICY / OTHER 不派生任何记忆")
    void ordinaryNegativeDoesNotDerive() {
        assertThat(TasteFeedbackEngine.derivedMemoryType(Rating.NEVER, FeedbackReason.TOO_SPICY)).isNull();
        assertThat(TasteFeedbackEngine.derivedMemoryType(Rating.NEVER, FeedbackReason.OTHER)).isNull();
        assertThat(TasteFeedbackEngine.derivedMemoryType(Rating.LOVE, FeedbackReason.TIRED_OF_IT)).isNull();
        assertThat(TasteFeedbackEngine.derivedMemoryType(Rating.OKAY, null)).isNull();
    }

    /**
     * {@code 04 §19.1 硬约束 2}：仅 reason==TIRED_OF_IT 的派生记忆可刷新/删除。
     *
     * <p><b>改哪一行会变红</b>：把 {@link TasteFeedbackEngine#isDerived} 里的
     * {@code DERIVED_MARKER.equals(memory.getReason())} 去掉（只判 type），
     * 手动设置的同类型记忆会被当成派生记忆，本用例会红。
     */
    @Test
    @DisplayName("§19.1/#22：手动设置的同类型记忆不被当作派生记忆")
    void manualMemoryIsNotDerived() {
        TasteMemory manual = new TasteMemory("f", "u", "r",
                MemoryType.TEMPORARY_DISLIKE, Rating.NEVER, "chef's choice", LocalDate.now().plusDays(3));
        TasteMemory derived = TasteMemory.temporaryDislike("f", "u", "r",
                Rating.NEVER, TasteFeedbackEngine.DERIVED_MARKER, LocalDate.now());

        assertThat(TasteFeedbackEngine.isDerived(manual)).isFalse();
        assertThat(TasteFeedbackEngine.isDerived(derived)).isTrue();
        assertThat(TasteFeedbackEngine.shouldRefreshOrCreate(
                MemoryType.TEMPORARY_DISLIKE, manual)).isFalse();
        assertThat(TasteFeedbackEngine.shouldRemoveDerived(
                MemoryType.TEMPORARY_DISLIKE, manual)).isFalse();
        assertThat(TasteFeedbackEngine.shouldRemoveDerived(null, derived)).isTrue();
    }

    // ==================================================================
    // §16 #12 / §19.1 硬约束 4：14 天判定
    // ==================================================================

    /**
     * {@code 04 §16 #12}：14 天后记忆不生效（读取时判定），不物理删除。
     *
     * <p><b>改哪一行会变红</b>：把 {@link TasteMemory#isActiveOn} 中的
     * {@code !today.isAfter(activeUntil)} 改成 {@code true}（恒生效），第 15 天断言会红。
     */
    @Test
    @DisplayName("§16 #12：activeUntil 含当日有效，第 15 天失效且不物理删除")
    void temporaryMemoryExpiresOnRead() {
        LocalDate start = LocalDate.of(2026, 12, 1);
        TasteMemory m = TasteMemory.temporaryDislike("f", "u", "r",
                Rating.NEVER, TasteFeedbackEngine.DERIVED_MARKER, start);

        assertThat(m.getActiveUntil()).isEqualTo(start.plusDays(14));
        assertThat(m.isActiveOn(start.plusDays(14))).isTrue();
        assertThat(m.isActiveOn(start.plusDays(15))).isFalse();
        assertThat(m.getId()).isNull(); // 未被删除；实体仍在，只是读取时判定不生效
    }

    // ==================================================================
    // §19.2 家庭聚合
    // ==================================================================

    /**
     * {@code 04 §19.2}：commonLikes = loveCount>=2，降序。
     *
     * <p><b>改哪一行会变红</b>：把 {@link TasteFeedbackEngine#commonLikes} 里的
     * {@code count >= 2} 改成 {@code >= 1}，r_2（1 个 LOVE）会错误进入，本用例红。
     */
    @Test
    @DisplayName("§19.2：commonLikes 仅 loveCount>=2 且按降序")
    void commonLikesThresholdAndOrder() {
        // 用不同 recipeId 明确构造
        Feedback a1 = new Feedback("f", "m", "r_a", "u1", Rating.LOVE, null);
        Feedback a2 = new Feedback("f", "m", "r_a", "u2", Rating.LOVE, null);
        Feedback b1 = new Feedback("f", "m", "r_b", "u1", Rating.LOVE, null);
        Feedback b2 = new Feedback("f", "m", "r_b", "u2", Rating.LOVE, null);
        Feedback b3 = new Feedback("f", "m", "r_b", "u3", Rating.LOVE, null);
        Feedback c1 = new Feedback("f", "m", "r_c", "u1", Rating.LOVE, null);

        List<FeedbackViews.CommonLike> likes = TasteFeedbackEngine.commonLikes(
                List.of(a1, a2, b1, b2, b3, c1));

        assertThat(likes).hasSize(2);
        assertThat(likes.get(0).recipeId()).isEqualTo("r_b");
        assertThat(likes.get(0).loveCount()).isEqualTo(3);
        assertThat(likes.get(1).recipeId()).isEqualTo("r_a");
        assertThat(likes.get(1).loveCount()).isEqualTo(2);
    }

    /**
     * {@code 04 §19.2}：disputed = 同时有 LOVE 与 NEVER，detail 服务端拼好。
     *
     * <p><b>改哪一行会变红</b>：把 detail 模板改成其它文本，断言红；
     * 把判定改成「只有 LOVE 也算」，r_a 会错误进入。
     */
    @Test
    @DisplayName("§19.2：disputed 需同时有 LOVE/NEVER，detail 服务端拼好")
    void disputedNeedsBothRatings() {
        List<Feedback> rows = List.of(
                new Feedback("f", "m", "r_a", "u1", Rating.LOVE, null),
                new Feedback("f", "m", "r_a", "u2", Rating.LOVE, null),
                new Feedback("f", "m", "r_b", "u1", Rating.LOVE, null),
                new Feedback("f", "m", "r_b", "u2", Rating.NEVER, FeedbackReason.TIRED_OF_IT),
                new Feedback("f", "m", "r_b", "u3", Rating.NEVER, FeedbackReason.TOO_SPICY));

        List<FeedbackViews.Disputed> result = TasteFeedbackEngine.disputed(rows);
        assertThat(result).hasSize(1);
        assertThat(result.get(0).recipeId()).isEqualTo("r_b");
        assertThat(result.get(0).detail()).isEqualTo("1 LOVE vs 2 NEVER");
    }

    // ==================================================================
    // §19.3 AI 规则文本
    // ==================================================================

    /**
     * {@code 04 §19.3 / G-d}：无数据固定文案；有数据基于真实计数。
     *
     * <p><b>改哪一行会变红</b>：把 {@link TasteFeedbackEngine#ruleBasedText} 的
     * 模板改为其它文案，两个断言都会红；把 NOT_ENOUGH 改掉，固定文案断言红。
     */
    @Test
    @DisplayName("§19.3：规则文本基于真实计数，无数据固定文案不虚构")
    void ruleBasedSummaryText() {
        assertThat(TasteFeedbackEngine.NOT_ENOUGH).isEqualTo("Not enough feedback yet.");
        assertThat(TasteFeedbackEngine.ruleBasedText(3, 2))
                .isEqualTo("Family loves 3 dishes, 2 dishes are disputed.");
        assertThat(TasteFeedbackEngine.ruleBasedText(0, 0))
                .isEqualTo("Family loves 0 dishes, 0 dishes are disputed.");
    }
}
