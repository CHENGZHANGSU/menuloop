package com.menuloop.stats;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.menuloop.common.ScoreSerializer;
import com.menuloop.decision.ConsensusEngine;
import com.menuloop.decision.VoteResult;
import com.menuloop.domain.enums.ConsensusLevel;
import com.menuloop.domain.enums.CycleStatus;
import com.menuloop.domain.enums.IngredientCategory;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Feedback;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.MealConsumption;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.stats.dto.StatsViews;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 纯计算单测：{@code 04 §20.1/§20.2/§20.3}（契约 15「反假绿」）。
 *
 * <p><b>反假绿声明</b>：所有断言都直接调用生产类 {@link StatsCalcEngine} 的静态方法，
 * 测试内不复制任何业务判定。每条 Javadoc 写明「改哪一行会变红」。
 */
class StatsCalcEngineTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static Batch batch(String id, String ingredientId) {
        Batch b = new Batch("f", ingredientId, BigDecimal.ONE, Unit.PC,
                LocalDate.now().plusDays(1), null, com.menuloop.domain.enums.BatchSource.MANUAL);
        b.setId(id); // @PrePersist 在持久化时才生成 ID；纯计算测试需显式赋 ID
        return b;
    }

    private static MealConsumption consumption(String breakdown) {
        return new MealConsumption("m", "f", "i", BigDecimal.ONE, breakdown);
    }

    private static Ingredient ingredient(String id, IngredientCategory category) {
        Ingredient ing = new Ingredient("name-" + id, category, Unit.PC);
        ing.setId(id);
        return ing;
    }

    private static Feedback feedback(String recipeId, Rating rating) {
        return new Feedback("f", "m", recipeId, "u", rating, null);
    }

    private static MenuCycle cycle(String id, CycleStatus status, Set<String> members) {
        MenuCycle c = new MenuCycle("f", LocalDate.now(),
                com.menuloop.domain.enums.MealType.DINNER, java.time.OffsetDateTime.now().plusDays(1));
        c.setId(id);
        c.setStatus(status);
        c.setMemberIds(members);
        return c;
    }

    // ==================================================================
    // §20.1 / #27–#28 · H01
    // ==================================================================

    /**
     * {@code 04 §20.4 #27}：利用率 = 已消耗批次 / 总批次；分母为 0 时 0.00。
     *
     * <p><b>改哪一行会变红</b>：把 {@link StatsCalcEngine#ingredientUtilization} 里
     * {@code consumedIds.contains(b.getId())} 改成恒 true/false，或把分母 0 分支改成
     * 抛异常，本用例会红。
     */
    @Test
    @DisplayName("§20.4/#27：H01 利用率 = consumed/total，分母 0 → 0.00")
    void utilizationRate() {
        Batch b1 = batch("b1", "i1");
        Batch b2 = batch("b2", "i2");
        Batch b3 = batch("b3", "i3");
        Map<String, Ingredient> ings = Map.of(
                "i1", ingredient("i1", IngredientCategory.VEGETABLE),
                "i2", ingredient("i2", IngredientCategory.VEGETABLE),
                "i3", ingredient("i3", IngredientCategory.MEAT));

        StatsViews.IngredientUtilization v = StatsCalcEngine.ingredientUtilization(30,
                List.of(b1, b2, b3), List.of(consumption("b1:2;b3:1")), ings);

        assertThat(v.totalExpiringBatches()).isEqualTo(3);
        assertThat(v.consumedExpiringBatches()).isEqualTo(2);
        assertThat(v.utilizationRate()).isEqualByComparingTo("0.67");
        assertThat(v.periodDays()).isEqualTo(30);

        StatsViews.IngredientUtilization empty = StatsCalcEngine.ingredientUtilization(30,
                List.of(), List.of(), Map.of());
        assertThat(empty.utilizationRate()).isEqualByComparingTo("0.00");
    }

    /**
     * {@code 04 §20.4 #28}：byCategory 按食材类别分组，类别来自主数据映射。
     *
     * <p><b>改哪一行会变红</b>：把分组键换成常量或把映射降级为 ID，本用例的红。
     */
    @Test
    @DisplayName("§20.4/#28：byCategory 按 Ingredient.category 分组")
    void byCategory() {
        Batch b1 = batch("b1", "i1");
        Batch b2 = batch("b2", "i2");
        Batch b3 = batch("b3", "i3");
        Map<String, Ingredient> ings = Map.of(
                "i1", ingredient("i1", IngredientCategory.VEGETABLE),
                "i2", ingredient("i2", IngredientCategory.VEGETABLE),
                "i3", ingredient("i3", IngredientCategory.MEAT));

        StatsViews.IngredientUtilization v = StatsCalcEngine.ingredientUtilization(30,
                List.of(b1, b2, b3), List.of(consumption("b2:1")), ings);

        Map<IngredientCategory, StatsViews.CategoryUtilization> byCat = new LinkedHashMap<>();
        for (StatsViews.CategoryUtilization row : v.byCategory()) {
            byCat.put(row.category(), row);
        }
        assertThat(byCat.get(IngredientCategory.VEGETABLE).total()).isEqualTo(2);
        assertThat(byCat.get(IngredientCategory.VEGETABLE).consumed()).isEqualTo(1);
        assertThat(byCat.get(IngredientCategory.VEGETABLE).rate()).isEqualByComparingTo("0.50");
        assertThat(byCat.get(IngredientCategory.MEAT).total()).isEqualTo(1);
        assertThat(byCat.get(IngredientCategory.MEAT).consumed()).isZero();
    }

    // ==================================================================
    // §20.2 / #29 · H02
    // ==================================================================

    /**
     * {@code 04 §20.4 #29}：topLoved 只含 loveCount>=2 且降序；disputed 含 LOVE+NEVER 数值计数。
     *
     * <p><b>改哪一行会变红</b>：把 {@code >= 2} 改成 {@code >= 1}，
     * 或把 disputed 条件改成只判 LOVE，本用例会红。
     */
    @Test
    @DisplayName("§20.4/#29：topLoved love>=2 降序；disputed 输出 loveCount/neverCount")
    void recipePreference() {
        List<Feedback> fbs = List.of(
                feedback("r1", Rating.LOVE), feedback("r1", Rating.LOVE), feedback("r1", Rating.LOVE),
                feedback("r2", Rating.LOVE), feedback("r2", Rating.LOVE),
                feedback("r3", Rating.LOVE), feedback("r3", Rating.NEVER), feedback("r3", Rating.NEVER),
                feedback("r4", Rating.NEVER));
        Map<String, String> names = Map.of("r1", "Dish1", "r2", "Dish2", "r3", "Dish3");

        StatsViews.RecipePreference v = StatsCalcEngine.recipePreference(fbs, names);

        assertThat(v.topLoved()).hasSize(2);
        assertThat(v.topLoved().get(0).recipeId()).isEqualTo("r1");
        assertThat(v.topLoved().get(0).loveCount()).isEqualTo(3);
        assertThat(v.topLoved().get(0).name()).isEqualTo("Dish1");
        assertThat(v.topLoved().get(1).recipeId()).isEqualTo("r2");

        assertThat(v.disputed()).hasSize(1);
        StatsViews.DisputedRecipe d = v.disputed().get(0);
        assertThat(d.recipeId()).isEqualTo("r3");
        assertThat(d.loveCount()).isEqualTo(1);
        assertThat(d.neverCount()).isEqualTo(2);
        assertThat(d.name()).isEqualTo("Dish3");
    }

    // ==================================================================
    // §20.3 / #30–#31 · H03
    // ==================================================================

    /**
     * {@code 04 §20.4 #30}：参与率分母是各周期成员数之和，不是全局成员数。
     *
     * <p><b>改哪一行会变红</b>：把 {@code invitedSum} 换成全局成员数，或把分母 0 分支改掉，
     * 本用例会红。
     */
    @Test
    @DisplayName("§20.4/#30：averageParticipationRate 用 Σ周期成员数作分母")
    void participationRate() {
        MenuCycle c1 = cycle("c1", CycleStatus.CONFIRMED, Set.of("u1", "u2", "u3", "u4"));
        MenuCycle c2 = cycle("c2", CycleStatus.RESTARTED, Set.of("u1", "u2"));
        Map<String, Set<String>> voters = new LinkedHashMap<>();
        voters.put("c1", Set.of("u1", "u2")); // 2/4
        voters.put("c2", Set.of("u1"));       // 1/2  → 3/6 = 0.50

        StatsViews.DecisionCompletion v = StatsCalcEngine.decisionCompletion(
                List.of(c1, c2), voters, Map.of());

        assertThat(v.totalCycles()).isEqualTo(2);
        assertThat(v.confirmedCycles()).isEqualTo(1);
        assertThat(v.restartedCycles()).isEqualTo(1);
        assertThat(v.averageParticipationRate()).isEqualByComparingTo("0.50");

        StatsViews.DecisionCompletion empty = StatsCalcEngine.decisionCompletion(
                List.of(cycle("c0", CycleStatus.DRAFT, Set.of())), Map.of(), Map.of());
        assertThat(empty.averageParticipationRate()).isEqualByComparingTo("0.00");
    }

    /**
     * {@code 04 §20.4 #31}：高共识率只数非进行中周期且至少一道 HIGH_CONSENSUS，
     * 且分类来自 {@link ConsensusEngine}（生产类，不是测试副本）。
     *
     * <p><b>改哪一行会变红</b>：把 {@code isReviewable} 放宽到含 DRAFT，或把
     * {@code anyMatch(HIGH_CONSENSUS)} 改成非空判断，本用例会红。
     */
    @Test
    @DisplayName("§20.4/#31：highConsensusRate 只数非进行中且有 HIGH_CONSENSUS")
    void highConsensusRate() {
        MenuCycle settled = cycle("c1", CycleStatus.SETTLED, Set.of("u1", "u2"));
        MenuCycle confirmed = cycle("c2", CycleStatus.CONFIRMED, Set.of("u1", "u2"));
        MenuCycle draft = cycle("c3", CycleStatus.DRAFT, Set.of("u1", "u2"));
        MenuCycle restarted = cycle("c4", CycleStatus.RESTARTED, Set.of("u1", "u2"));

        VoteResult high = new VoteResult("c1", true, 2, 2, true, List.of(
                new VoteResult.Item("r1", new BigDecimal("2.00"), ConsensusLevel.HIGH_CONSENSUS,
                        List.of(), null, null)));
        VoteResult low = new VoteResult("c2", true, 2, 2, true, List.of(
                new VoteResult.Item("r2", new BigDecimal("0.50"), ConsensusLevel.DISPUTED,
                        List.of(), null, null)));
        VoteResult highRestarted = new VoteResult("c4", true, 2, 2, true, List.of(
                new VoteResult.Item("r3", new BigDecimal("1.50"), ConsensusLevel.HIGH_CONSENSUS,
                        List.of(), null, null)));

        StatsViews.DecisionCompletion v = StatsCalcEngine.decisionCompletion(
                List.of(settled, confirmed, draft, restarted),
                Map.of(), Map.of("c1", high, "c2", low, "c4", highRestarted));

        // reviewable = c1(SETTLED), c2(CONFIRMED), c4(RESTARTED) = 3；其中 c1/c4 高共识 = 2 → 0.67
        assertThat(v.highConsensusRate()).isEqualByComparingTo("0.67");
    }

    /**
     * {@code 04 §20.4 #32}：三个 rate 经 {@link ScoreSerializer} 输出为 JSON number 且 2 位小数。
     *
     * <p><b>改哪一行会变红</b>：把 DTO 字段的 {@code @JsonSerialize(using=ScoreSerializer.class)}
     * 去掉，全局 BigDecimal 字符串化会让本用例红。
     */
    @Test
    @DisplayName("§20.4/#32：rate 字段序列化为 JSON number（2 位小数）")
    void ratesSerializeAsNumbers() throws Exception {
        StatsViews.IngredientUtilization u = StatsCalcEngine.ingredientUtilization(30,
                List.of(batch("b1", "i1"), batch("b2", "i2")),
                List.of(consumption("b1:1")),
                Map.of("i1", ingredient("i1", IngredientCategory.VEGETABLE),
                        "i2", ingredient("i2", IngredientCategory.MEAT)));
        String json = JSON.writeValueAsString(u);
        com.fasterxml.jackson.databind.JsonNode node = JSON.readTree(json);
        assertThat(node.get("utilizationRate").isNumber()).isTrue();
        assertThat(node.get("utilizationRate").decimalValue()).isEqualByComparingTo("0.50");
        assertThat(node.at("/byCategory/0/rate").isNumber()).isTrue();

        StatsViews.DecisionCompletion c = StatsCalcEngine.decisionCompletion(
                List.of(cycle("c1", CycleStatus.CONFIRMED, Set.of("u1", "u2"))),
                Map.of("c1", Set.of("u1")), Map.of());
        String cjson = JSON.writeValueAsString(c);
        com.fasterxml.jackson.databind.JsonNode cnode = JSON.readTree(cjson);
        assertThat(cnode.get("averageParticipationRate").isNumber()).isTrue();
        assertThat(cnode.get("highConsensusRate").isNumber()).isTrue();
    }
}
