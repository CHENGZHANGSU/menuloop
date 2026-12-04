package com.menuloop.stats;

import com.menuloop.common.ApiResponse;
import com.menuloop.security.CurrentUserContext;
import com.menuloop.stats.dto.StatsViews;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 统计 HTTP 接口（契约 {@code 02} §H · v1.12.0，需求 H01–H03）。
 *
 * <p>三个端点都是家庭成员可读的只读统计；{@code familyId} 强制从
 * {@link CurrentUserContext#requireFamilyId()} 取（铁律 3），请求参数不含 familyId。
 *
 * <p>所有计算在服务端，前端不得自行重算（铁律 4）。
 */
@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    /** H01 · GET /api/stats/ingredient-utilization?periodDays=30 */
    @GetMapping("/ingredient-utilization")
    public ApiResponse<StatsViews.IngredientUtilization> ingredientUtilization(
            @RequestParam(value = "periodDays", required = false) Integer periodDays) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(statsService.ingredientUtilization(familyId, periodDays));
    }

    /** H02 · GET /api/stats/recipe-preference */
    @GetMapping("/recipe-preference")
    public ApiResponse<StatsViews.RecipePreference> recipePreference() {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(statsService.recipePreference(familyId));
    }

    /** H03 · GET /api/stats/decision-completion */
    @GetMapping("/decision-completion")
    public ApiResponse<StatsViews.DecisionCompletion> decisionCompletion() {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(statsService.decisionCompletion(familyId));
    }
}
