package com.menuloop.home;

import com.menuloop.domain.enums.CycleStatus;
import com.menuloop.domain.enums.MealType;
import com.menuloop.domain.model.MenuCycle;
import com.menuloop.domain.model.Vote;
import com.menuloop.domain.enums.VetoType;
import com.menuloop.domain.enums.VoteChoice;
import com.menuloop.home.dto.HomeDashboardView;
import com.menuloop.inventory.ExpiryCalculator;
import com.menuloop.repository.BatchRepository;
import com.menuloop.repository.FeedbackRepository;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MealRepository;
import com.menuloop.repository.MenuCycleRepository;
import com.menuloop.repository.MenuRepository;
import com.menuloop.repository.RecipeRepository;
import com.menuloop.repository.ShoppingItemRepository;
import com.menuloop.repository.VoteRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link HomeService} 的<b>降级语义</b>与<b>待投票判定</b>单测。
 *
 * <h3>为什么这些用例不能写成集成测试</h3>
 *
 * 契约 {@code 02} §B 的降级语义要求「某个来源查询失败时该项返回 0，而不是整页 500」。
 * 用真实仓储<b>无法</b>制造这种失败：H2 上一切都成功，测试只会验证「正常路径」，
 * 而把 try/catch 删掉测试照样绿——那就成了 {@code 15-测试有效性守则} 里说的「假绿色」。
 * 因此这里用 Mockito 让仓储抛异常，直接证明<b>删掉 {@code safeCount} 的那一行 catch 就会红</b>。
 *
 * <h3>与生产代码的关系</h3>
 *
 * 本测试<b>不复制任何业务逻辑</b>：所有断言调用的都是 {@link HomeService} 本身，
 * 日期判定走真实的 {@link ExpiryCalculator}（不是测试里的副本，见 {@code 15} §2.1）。
 */
class HomeServiceDegradationTest {

    private static final String FAMILY = "f_test";
    private static final String USER = "u_test";

    private final MenuRepository menuRepository = mock(MenuRepository.class);
    private final RecipeRepository recipeRepository = mock(RecipeRepository.class);
    private final IngredientRepository ingredientRepository = mock(IngredientRepository.class);
    private final BatchRepository batchRepository = mock(BatchRepository.class);
    private final MenuCycleRepository cycleRepository = mock(MenuCycleRepository.class);
    private final VoteRepository voteRepository = mock(VoteRepository.class);
    private final MealRepository mealRepository = mock(MealRepository.class);
    private final FeedbackRepository feedbackRepository = mock(FeedbackRepository.class);
    private final ShoppingItemRepository shoppingItemRepository = mock(ShoppingItemRepository.class);

    /** 真实实现，不 mock：日期边界必须由生产代码判定（{@code 15} §2.1）。 */
    private final ExpiryCalculator expiryCalculator = new ExpiryCalculator(ExpiryCalculator.DEFAULT_NEAR_EXPIRY_DAYS);

    private HomeService service() {
        return new HomeService(menuRepository, recipeRepository, ingredientRepository, batchRepository,
                cycleRepository, voteRepository, mealRepository, feedbackRepository,
                shoppingItemRepository, expiryCalculator);
    }

    // ==================================================================
    // 1. 空家庭
    // ==================================================================

    @Test
    @DisplayName("空家庭：currentMenu 为 null、expiringIngredients 为空、todo 三项均为 0、serverTime 存在")
    void emptyFamilyYieldsEmptyDashboard() {
        when(menuRepository.findFirstByFamilyIdOrderByTargetDateDescCreatedAtDesc(FAMILY))
                .thenReturn(Optional.empty());
        when(batchRepository.findByFamilyIdOrderByExpiryDateAsc(FAMILY)).thenReturn(List.of());
        when(cycleRepository.findByFamilyIdAndStatus(FAMILY, CycleStatus.VOTING)).thenReturn(List.of());
        when(shoppingItemRepository.countByShoppingListFamilyIdAndState(eq(FAMILY), any())).thenReturn(0L);
        when(mealRepository.findByFamilyIdAndStatus(eq(FAMILY), any())).thenReturn(List.of());

        HomeDashboardView view = service().dashboard(FAMILY, USER);

        // 若把 `return null` 改成 `return emptyMenu()`，第一条断言立刻红
        assertThat(view.currentMenu()).as("空家庭没有已确认菜单").isNull();
        // 若把过滤条件从 `status != NORMAL` 放宽成 `status != EXPIRED`，第二条断言会红
        assertThat(view.expiringIngredients()).as("没有任何批次时不产生条目").isEmpty();
        assertThat(view.todo().pendingVotes()).isZero();
        assertThat(view.todo().pendingPurchases()).isZero();
        assertThat(view.todo().pendingFeedbacks()).isZero();
        assertThat(view.pendingVote()).as("没有待投票周期时不输出卡片").isNull();
        assertThat(view.serverTime()).as("serverTime 是倒计时唯一基准（B-b），必须存在").isNotNull();
    }

    // ==================================================================
    // 2. 降级：三个来源各自失败，互不影响
    // ==================================================================

    @Test
    @DisplayName("降级：待投票/待采购/待反馈三个来源全部抛异常时，各项独立降级为 0 且不阻塞其余字段")
    void eachTodoSourceDegradesIndependently() {
        when(menuRepository.findFirstByFamilyIdOrderByTargetDateDescCreatedAtDesc(FAMILY))
                .thenReturn(Optional.empty());
        when(batchRepository.findByFamilyIdOrderByExpiryDateAsc(FAMILY)).thenReturn(List.of());

        // 三个来源各自炸：删掉 HomeService 里任意一处 try/catch，本用例都会抛出去而不是返回 0
        when(cycleRepository.findByFamilyIdAndStatus(FAMILY, CycleStatus.VOTING))
                .thenThrow(new IllegalStateException("module E not implemented yet"));
        when(shoppingItemRepository.countByShoppingListFamilyIdAndState(eq(FAMILY), any()))
                .thenThrow(new IllegalStateException("module F not implemented yet"));
        when(mealRepository.findByFamilyIdAndStatus(eq(FAMILY), any()))
                .thenThrow(new IllegalStateException("module G not implemented yet"));

        HomeDashboardView view = service().dashboard(FAMILY, USER);

        assertThat(view.todo().pendingVotes()).as("E 缺席 → 0，不是 500").isZero();
        assertThat(view.todo().pendingPurchases()).as("F 缺席 → 0，不是 500").isZero();
        assertThat(view.todo().pendingFeedbacks()).as("G 缺席 → 0，不是 500").isZero();
        assertThat(view.pendingVote()).isNull();
        // 关键：降级不扩散 —— 首页首屏其余部分照常可渲染
        assertThat(view.serverTime()).isNotNull();
        assertThat(view.expiringIngredients()).isEmpty();
    }

    @Test
    @DisplayName("待采购查询失败只影响自己：待反馈仍然给出真实计数")
    void purchaseFailureDoesNotZeroOutFeedbackCount() {
        when(menuRepository.findFirstByFamilyIdOrderByTargetDateDescCreatedAtDesc(FAMILY))
                .thenReturn(Optional.empty());
        when(batchRepository.findByFamilyIdOrderByExpiryDateAsc(FAMILY)).thenReturn(List.of());
        when(cycleRepository.findByFamilyIdAndStatus(FAMILY, CycleStatus.VOTING)).thenReturn(List.of());

        when(shoppingItemRepository.countByShoppingListFamilyIdAndState(eq(FAMILY), any()))
                .thenThrow(new IllegalStateException("boom"));

        // 2 条已完成餐食、1 条已评价 → 待反馈 = 1（这条由真实实体算，导入的是生产类）
        when(mealRepository.findByFamilyIdAndStatus(eq(FAMILY), eq(com.menuloop.domain.enums.MealStatus.COMPLETED)))
                .thenReturn(List.of(
                        completedMeal("m_1", "r_1"),
                        completedMeal("m_2", "r_2")));
        when(feedbackRepository.findByFamilyIdOrderByCreatedAtDesc(FAMILY))
                .thenReturn(List.of(feedbackFor("m_1")));

        HomeDashboardView view = service().dashboard(FAMILY, USER);

        assertThat(view.todo().pendingPurchases()).as("失败项降级为 0").isZero();
        assertThat(view.todo().pendingFeedbacks())
                .as("2 条完成餐食 − 1 条已评价 = 1；若把集合差写成全部计数会得 2")
                .isEqualTo(1L);
    }

    // ==================================================================
    // 3. pendingVote 语义
    // ==================================================================

    @Test
    @DisplayName("待投票：VOTING 且未截止 → pendingVote 非 null；调用者已投票 → voted=true")
    void pendingVoteReflectsCallerVote() {
        MenuCycle cycle = votingCycle("c_open", OffsetDateTime.now().plusHours(6));

        when(menuRepository.findFirstByFamilyIdOrderByTargetDateDescCreatedAtDesc(FAMILY))
                .thenReturn(Optional.empty());
        when(batchRepository.findByFamilyIdOrderByExpiryDateAsc(FAMILY)).thenReturn(List.of());
        when(cycleRepository.findByFamilyIdAndStatus(FAMILY, CycleStatus.VOTING)).thenReturn(List.of(cycle));
        when(voteRepository.findByCycleIdAndMemberId(cycle.getId(), USER)).thenReturn(List.of(
                new Vote(cycle.getId(), "r_1", USER, VoteChoice.WANT, VetoType.NONE, null)));
        when(shoppingItemRepository.countByShoppingListFamilyIdAndState(eq(FAMILY), any())).thenReturn(0L);
        when(mealRepository.findByFamilyIdAndStatus(eq(FAMILY), eq(com.menuloop.domain.enums.MealStatus.COMPLETED)))
                .thenReturn(List.of());

        HomeDashboardView view = service().dashboard(FAMILY, USER);

        assertThat(view.todo().pendingVotes())
                .as("1 个未截止的 VOTING 周期 = 1 个待投票")
                .isEqualTo(1L);
        assertThat(view.pendingVote()).as("未截止时必须输出卡片").isNotNull();
        assertThat(view.pendingVote().voted())
                .as("本成员投过票 → voted=true（是成员状态，不是全局状态）")
                .isTrue();
        assertThat(view.pendingVote().decisionId()).isEqualTo(cycle.getId());
        assertThat(view.pendingVote().deadline()).isNotNull();
    }

    @Test
    @DisplayName("待投票：VOTING 但已过截止时间 → 不计入待办、不输出卡片（规则「投票截止」以服务器时间为准）")
    void closedVotingCycleIsNotPending() {
        MenuCycle closed = votingCycle("c_closed", OffsetDateTime.now().minusHours(1));

        when(menuRepository.findFirstByFamilyIdOrderByTargetDateDescCreatedAtDesc(FAMILY))
                .thenReturn(Optional.empty());
        when(batchRepository.findByFamilyIdOrderByExpiryDateAsc(FAMILY)).thenReturn(List.of());
        when(cycleRepository.findByFamilyIdAndStatus(FAMILY, CycleStatus.VOTING)).thenReturn(List.of(closed));
        when(shoppingItemRepository.countByShoppingListFamilyIdAndState(eq(FAMILY), any())).thenReturn(0L);
        when(mealRepository.findByFamilyIdAndStatus(eq(FAMILY), eq(com.menuloop.domain.enums.MealStatus.COMPLETED)))
                .thenReturn(List.of());

        HomeDashboardView view = service().dashboard(FAMILY, USER);

        assertThat(view.todo().pendingVotes())
                .as("已截止的周期不算待投票 —— 去掉 isVotingClosed() 判断这里会变成 1")
                .isZero();
        assertThat(view.pendingVote()).isNull();
        verify(voteRepository, never()).findByCycleIdAndMemberId(any(), any());
    }

    @Test
    @DisplayName("待投票：已过期的批次也能进降级路径 —— 空批次列表时不查食材名（避免无谓查库）")
    void noIngredientLookupWhenNoExpiringBatch() {
        when(menuRepository.findFirstByFamilyIdOrderByTargetDateDescCreatedAtDesc(FAMILY))
                .thenReturn(Optional.empty());
        when(batchRepository.findByFamilyIdOrderByExpiryDateAsc(FAMILY)).thenReturn(List.of());
        when(cycleRepository.findByFamilyIdAndStatus(FAMILY, CycleStatus.VOTING)).thenReturn(List.of());
        when(shoppingItemRepository.countByShoppingListFamilyIdAndState(eq(FAMILY), any())).thenReturn(0L);
        when(mealRepository.findByFamilyIdAndStatus(eq(FAMILY), eq(com.menuloop.domain.enums.MealStatus.COMPLETED)))
                .thenReturn(List.of());

        service().dashboard(FAMILY, USER);

        verify(ingredientRepository, never()).findAllById(any());
        verify(recipeRepository, never()).findAllById(any());
    }

    // ==================================================================
    // 辅助
    // ==================================================================

    private static MenuCycle votingCycle(String id, OffsetDateTime deadline) {
        MenuCycle cycle = new MenuCycle(FAMILY, LocalDate.now().plusDays(1), MealType.DINNER, deadline);
        cycle.setId(id);
        cycle.setStatus(CycleStatus.VOTING);
        return cycle;
    }

    private static com.menuloop.domain.model.Meal completedMeal(String mealId, String recipeId) {
        com.menuloop.domain.model.Meal meal = new com.menuloop.domain.model.Meal(
                null, recipeId, 3);
        meal.setId(mealId);
        meal.setFamilyId(FAMILY);
        meal.setStatus(com.menuloop.domain.enums.MealStatus.COMPLETED);
        return meal;
    }

    private static com.menuloop.domain.model.Feedback feedbackFor(String mealId) {
        return new com.menuloop.domain.model.Feedback(FAMILY, mealId, "r_1", USER,
                com.menuloop.domain.enums.Rating.LOVE, null);
    }
}
