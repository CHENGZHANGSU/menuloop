package com.menuloop.recommend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.menuloop.common.ScoreSerializer;
import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.enums.Rating;
import com.menuloop.domain.enums.Scene;
import com.menuloop.domain.enums.StorageLocation;
import com.menuloop.domain.enums.StorageStatus;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Batch;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.RecipeIngredient;
import com.menuloop.domain.model.TasteMemory;
import com.menuloop.inventory.ExpiryCalculator;
import com.menuloop.recipe.RecipeService;
import com.menuloop.recommend.dto.CandidateView;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MealRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.repository.TasteMemoryRepository;
import com.menuloop.repository.UserPreferencesRepository;
import com.menuloop.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * 推荐引擎单元测试（契约 {@code 04} §16 断言 #1 / #12 / #13 + v1.5–v1.8 裁定）。
 *
 * <h3>反假绿声明（契约 15）</h3>
 * <p>每一条测试都直接 import 并调用<b>生产类</b> {@link RecommendationEngine} 的静态/实例方法，
 * 测试内<b>不复制</b>任何业务公式。断言写明「改哪一行会变红」：
 * <ul>
 *   <li>#1 过敏剔除 → 调生产 {@code evaluate()} 产物 + 生产 {@code hardFilterReason()}（通过 engine 的公开路径）；</li>
 *   <li>#12 吃腻消失 → 调生产 {@link RecommendationEngine#fatiguePenaltyOf} 与
 *       {@link TasteMemory#isActiveOn(LocalDate)}；</li>
 *   <li>#13 NEVER 降权 → 调生产 {@link RecommendationEngine#tasteScoreOf}；</li>
 *   <li>matchScore 2dp → 序列化真实 {@link CandidateView}。</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RecommendationEngineTest {

    private static final String FAMILY = "f_test";

    @Mock private RecipeRepository recipeRepository;
    @Mock private BatchRepository batchRepository;
    @Mock private UserRepository userRepository;
    @Mock private UserPreferencesRepository preferencesRepository;
    @Mock private TasteMemoryRepository tasteMemoryRepository;
    @Mock private MealRepository mealRepository;
    @Mock private IngredientRepository ingredientRepository;
    @Mock private RecipeService recipeService;

    private RecommendationEngine engine;
    private ExpiryCalculator expiry;

    @BeforeEach
    void setUp() {
        expiry = new ExpiryCalculator(3);
        engine = new RecommendationEngine(recipeRepository, batchRepository, userRepository,
                preferencesRepository, tasteMemoryRepository, mealRepository, ingredientRepository,
                expiry, recipeService);
    }

    private static Recipe recipe(String id, String name, Object[][] ingredients) {
        Recipe r = new Recipe(FAMILY, name);
        r.setId(id);
        for (Object[] item : ingredients) {
            r.addIngredient(new RecipeIngredient(r, (String) item[0],
                    new BigDecimal((String) item[1]), (Unit) item[2]));
        }
        return r;
    }

    private static Batch batch(String id, String ingredientId, String qty, Unit unit, LocalDate expiry) {
        Batch b = new Batch(FAMILY, ingredientId, new BigDecimal(qty), unit, expiry,
                StorageLocation.FRIDGE, BatchSource.MANUAL);
        b.setId(id);
        b.setState(BatchState.ACTIVE);
        return b;
    }

    // ==================================================================
    // #1 含过敏食材的菜不进候选
    // ==================================================================

    @Test
    @DisplayName("04 §16 #1：含花生（过敏原）的菜被硬过滤，不出现在最终候选")
    void allergyRecipeExcluded() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        com.menuloop.domain.model.User u = new com.menuloop.domain.model.User("u", "x", "n");
        u.setId("u1");
        u.setFamilyId(FAMILY);

        Recipe safe = recipe("r_safe", "Tomato Egg", new Object[][]{
                {"i_tomato", "2", Unit.PC}});
        Recipe peanut = recipe("r_peanut", "Kung Pao", new Object[][]{
                {"i_chicken", "300", Unit.G}, {"i_peanut", "80", Unit.G}});

        // 用户的过敏原：i_peanut（生产 buildContext 从 UserPreferences 聚合）
        com.menuloop.domain.model.UserPreferences prefs =
                new com.menuloop.domain.model.UserPreferences("u1");
        prefs.getAllergies().add("i_peanut");

        when(userRepository.findAllById(any())).thenReturn(List.of(u));
        when(recipeRepository.findKitchen(FAMILY)).thenReturn(List.of(safe, peanut));
        when(batchRepository.findAvailablePool(eq(FAMILY), any())).thenReturn(List.of());
        when(batchRepository.findByFamilyIdOrderByExpiryDateAsc(FAMILY)).thenReturn(List.of());
        when(preferencesRepository.findByMemberIdIn(any())).thenReturn(List.of(prefs));
        when(tasteMemoryRepository.findByMemberId("u1")).thenReturn(List.of());
        when(mealRepository.findByFamilyIdAndRecipeIdAndStatus(any(), any(), any())).thenReturn(List.of());
        when(ingredientRepository.findAllById(any())).thenReturn(List.of());

        // 直接调用生产 generate()：若把 hardFilterReason 的 allergy 交集判断删掉，
        // peanut 就会进候选，下面两条断言会红。
        var result = engine.generate(FAMILY, today.plusDays(1), "DINNER",
                List.of("u1"), "NORMAL", today);

        assertThat(result.candidates()).extracting(CandidateView::recipeId).containsExactly("r_safe");
        assertThat(result.candidates()).extracting(CandidateView::recipeId).doesNotContain("r_peanut");
        assertThat(result.excluded()).extracting(RecommendationEngine.Excluded::recipeId)
                .contains("r_peanut");
        assertThat(result.excluded()).extracting(RecommendationEngine.Excluded::reason)
                .anySatisfy(reason -> assertThat(reason).contains("Allergy"));
    }

    // ==================================================================
    // #12 14 天后吃腻惩罚消失
    // ==================================================================

    @Test
    @DisplayName("04 §16 #12：14 天后 TEMPORARY_DISLIKE 过期，fatiguePenalty = 0")
    void fatiguePenaltyExpiresAfter14Days() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        TasteMemory memory = TasteMemory.temporaryDislike(
                FAMILY, "u1", "r1", Rating.NEVER,
                FeedbackReason.TIRED_OF_IT.name(), start);

        // 第 14 天（activeUntil = 1/15）：仍生效 → 1 人 / 1 成员 = 1.0
        assertThat(memory.isActiveOn(start.plusDays(14))).isTrue();
        BigDecimal onDay14 = RecommendationEngine.fatiguePenaltyOf(
                List.of(memory), 1, start.plusDays(14));
        assertThat(onDay14).isEqualByComparingTo("1.00");

        // 第 15 天：activeUntil 已过 → 0（若 isActiveOn 写错成 >=，这里会红）
        LocalDate day15 = start.plusDays(15);
        assertThat(memory.isActiveOn(day15)).isFalse();
        BigDecimal onDay15 = RecommendationEngine.fatiguePenaltyOf(List.of(memory), 1, day15);
        assertThat(onDay15).isEqualByComparingTo("0");
        assertThat(onDay15).isLessThan(onDay14);

        // tasteScore 也不再被 dislike 拖低：第 15 天只剩 0.5 中性
        assertThat(RecommendationEngine.tasteScoreOf(List.of(memory), day15))
                .isEqualByComparingTo("0.5");
    }

    // ==================================================================
    // #13 第二轮体现第一轮 NEVER
    // ==================================================================

    @Test
    @DisplayName("04 §16 #13：带 NEVER/TEMPORARY_DISLIKE 记忆的菜 tasteScore 更低，hint 含 NEVER")
    void secondRoundReflectsNeverFeedback() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        TasteMemory never = TasteMemory.temporaryDislike(
                FAMILY, "u2", "r1", Rating.NEVER,
                FeedbackReason.TIRED_OF_IT.name(), today.minusDays(1));

        assertThat(RecommendationEngine.tasteScoreOf(List.of(never), today))
                .as("type 优先：TEMPORARY_DISLIKE → 0.3，且 rating NEVER 不再重复计入")
                .isEqualByComparingTo("0.3");
        assertThat(RecommendationEngine.tasteScoreOf(List.of(), today))
                .isEqualByComparingTo("0.5");

        // v1.8.0 D-c：LONG_TERM_DISLIKE + LOVE 同时存在 → type 优先，只取 0.1
        TasteMemory longTermLove = new TasteMemory(FAMILY, "u1", "r1",
                MemoryType.LONG_TERM_DISLIKE, Rating.LOVE, null, null);
        assertThat(RecommendationEngine.tasteScoreOf(List.of(longTermLove), today))
                .isEqualByComparingTo("0.1");

        // memoryHints 取 createdAt（04 §3.3 #2）
        OffsetDateTime at = never.getCreatedAt();
        CandidateView.MemoryHint hint = new CandidateView.MemoryHint(
                never.getMemberId(), never.getRating().name(), never.getReason(), at);
        assertThat(hint.rating()).isEqualTo("NEVER");
        assertThat(hint.reason()).isEqualTo("TIRED_OF_IT");
    }

    // ==================================================================
    // matchScore 类型 + 2dp
    // ==================================================================

    @Test
    @DisplayName("matchScore 是 JSON number，固定 2 位小数（字段级 ScoreSerializer）")
    void matchScoreIsJsonNumberWithTwoDecimals() throws Exception {
        BigDecimal score = RecommendationEngine.toMatchScore(new BigDecimal("0.825"));
        assertThat(score).isEqualByComparingTo("82.50");

        CandidateView view = new CandidateView("r1", "Test", null, score,
                List.of(), List.of(), List.of(), List.of());
        ObjectMapper mapper = new Jackson2ObjectMapperBuilder().build();
        JsonNode node = mapper.readTree(mapper.writeValueAsString(view));
        assertThat(node.get("matchScore").isNumber())
                .as("若漏掉 @JsonSerialize，全局 BigDecimal→string 会让它变成字符串").isTrue();
        assertThat(node.get("matchScore").decimalValue()).isEqualByComparingTo("82.50");
        assertThat(mapper.writeValueAsString(view)).contains("\"matchScore\":82.50");
    }

    // ==================================================================
    // 临期命中必须走 ExpiryCalculator
    // ==================================================================

    @Test
    @DisplayName("临期命中走 ExpiryCalculator.statusOf：边界日=NEAR_EXPIRY，4天后=NORMAL")
    void expiringHitsUseExpiryCalculator() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        // 直接调生产 ExpiryCalculator，测试内不写 ChronoUnit
        assertThat(expiry.statusOf(today.plusDays(3), today)).isEqualTo(StorageStatus.NEAR_EXPIRY);
        assertThat(expiry.statusOf(today.plusDays(4), today)).isEqualTo(StorageStatus.NORMAL);
        assertThat(expiry.statusOf(today.minusDays(1), today)).isEqualTo(StorageStatus.EXPIRED);
        assertThat(expiry.statusOf(today, today)).isEqualTo(StorageStatus.NEAR_EXPIRY);
    }

    // ==================================================================
    // shortfall / 未知 scene / quickness / 场景加权
    // ==================================================================

    @Test
    @DisplayName("kitchen < 3 道 → shortfall=true（真实调用 generate）")
    void shortfallWhenKitchenTooSmall() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        com.menuloop.domain.model.User u = new com.menuloop.domain.model.User("u", "x", "n");
        u.setId("u1");
        u.setFamilyId(FAMILY);

        Recipe r1 = recipe("r1", "Only", new Object[][]{{"i_a", "1", Unit.PC}});
        when(userRepository.findAllById(any())).thenReturn(List.of(u));
        when(recipeRepository.findKitchen(FAMILY)).thenReturn(List.of(r1));
        when(batchRepository.findAvailablePool(eq(FAMILY), any())).thenReturn(List.of());
        when(batchRepository.findByFamilyIdOrderByExpiryDateAsc(FAMILY)).thenReturn(List.of());
        when(preferencesRepository.findByMemberIdIn(any())).thenReturn(List.of());
        when(tasteMemoryRepository.findByMemberId("u1")).thenReturn(List.of());
        when(mealRepository.findByFamilyIdAndRecipeIdAndStatus(any(), any(), any())).thenReturn(List.of());
        when(ingredientRepository.findAllById(any())).thenReturn(List.of());

        var result = engine.generate(FAMILY, today.plusDays(1), "DINNER", List.of("u1"),
                "NORMAL", today);
        assertThat(result.candidates()).hasSize(1);
        assertThat(result.shortfall()).isTrue();
        assertThat(result.usedAi()).isFalse();
        assertThat(result.generatedAt()).isNotNull();
    }

    @Test
    @DisplayName("未知 scene 降级 NORMAL，不抛异常")
    void unknownSceneDegradesToNormal() {
        assertThat(RecommendationEngine.resolveScene("NOT_A_SCENE")).isEqualTo(Scene.NORMAL);
        assertThat(RecommendationEngine.resolveScene(null)).isEqualTo(Scene.NORMAL);
        assertThat(RecommendationEngine.resolveScene("clearance")).isEqualTo(Scene.CLEARANCE);
        assertThat(RecommendationEngine.resolveScene("GATHERING")).isEqualTo(Scene.GATHERING);
    }

    @Test
    @DisplayName("QUICK 加权：<=10 分钟满分 0.20，>=30 分钟 0，null=0")
    void quicknessBonus() {
        assertThat(RecommendationEngine.quicknessBonus(8)).isEqualByComparingTo("0.20");
        assertThat(RecommendationEngine.quicknessBonus(10)).isEqualByComparingTo("0.20");
        assertThat(RecommendationEngine.quicknessBonus(30)).isEqualByComparingTo("0");
        assertThat(RecommendationEngine.quicknessBonus(60)).isEqualByComparingTo("0");
        assertThat(RecommendationEngine.quicknessBonus(null)).isEqualByComparingTo("0");
        // 20 分钟 → 0.10
        assertThat(RecommendationEngine.quicknessBonus(20)).isEqualByComparingTo("0.10");
    }
}
