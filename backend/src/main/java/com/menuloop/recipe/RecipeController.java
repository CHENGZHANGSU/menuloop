package com.menuloop.recipe;

import com.menuloop.common.ApiResponse;
import com.menuloop.recipe.dto.RecipeRequests;
import com.menuloop.recipe.dto.RecipeView;
import com.menuloop.security.CurrentUserContext;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 菜品库接口（契约 {@code 02} §D，需求 D01 / D08）。
 *
 * <h3>权限矩阵</h3>
 * <ul>
 *   <li>{@code GET /api/recipes}、{@code GET /api/recipes/history} 对全体家庭成员开放；</li>
 *   <li>{@code POST} / {@code PUT} 为 ADMIN 专属，且
 *       {@code requireAdmin()} 先于 {@code requireFamilyId()} 执行——
 *       非管理员拿到 {@code 40302} 而不是 {@code 40301}。</li>
 * </ul>
 *
 * <p><b>铁律 3</b>：所有 {@code familyId} 只从 {@link CurrentUserContext#requireFamilyId()} 取。
 */
@RestController
@RequestMapping("/api/recipes")
public class RecipeController {

    private final RecipeService recipeService;
    private final OnlineRecipeService onlineRecipeService;

    public RecipeController(RecipeService recipeService, OnlineRecipeService onlineRecipeService) {
        this.recipeService = recipeService;
        this.onlineRecipeService = onlineRecipeService;
    }

    /** D01：分页菜品库（家庭 ∪ 预置）。 */
    @GetMapping
    public ApiResponse<RecipeService.RecipePage> list(
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(recipeService.list(familyId, query, normalizePage(page), normalizeSize(size)));
    }

    /** D01：新建菜品（ADMIN）。 */
    @PostMapping
    public ApiResponse<Map<String, RecipeView>> create(
            @RequestBody(required = false) RecipeRequests.Write request) {
        requireAdminFamily();
        RecipeView recipe = recipeService.create(CurrentUserContext.requireFamilyId(), request);
        return ApiResponse.ok(Map.of("recipe", recipe));
    }

    /** D01：编辑菜品（ADMIN）。预置菜 / 跨家庭 → 40301。 */
    @PutMapping("/{recipeId}")
    public ApiResponse<Map<String, RecipeView>> update(
            @PathVariable("recipeId") String recipeId,
            @RequestBody(required = false) RecipeRequests.Write request) {
        requireAdminFamily();
        RecipeView recipe = recipeService.update(CurrentUserContext.requireFamilyId(), recipeId, request);
        return ApiResponse.ok(Map.of("recipe", recipe));
    }

    /** D08：历史菜品复用（本家庭 Menu→Meal 去重）。 */
    @GetMapping("/history")
    public ApiResponse<Map<String, List<RecipeView>>> history() {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(Map.of("items", recipeService.history(familyId)));
    }

    /**
     * 线上菜谱搜索（2026-12，Dish library "网上菜谱" 区，TheMealDB 代理）。
     *
     * <p><b>永不 5xx</b>：外部源断网/超时/解析失败时返回
     * {@code {online:false, items:[]}}——前端据此隐藏在线区，本地做过的菜照常渲染。
     * 空 query 返回 {@code online:true, items:[]}（搜索语义下不算故障）。
     */
    @GetMapping("/online")
    public ApiResponse<OnlineRecipeService.OnlineSearchResult> searchOnline(
            @RequestParam(required = false) String query) {
        return ApiResponse.ok(onlineRecipeService.search(query));
    }

    private static void requireAdminFamily() {
        CurrentUserContext.requireAdmin();
        CurrentUserContext.requireFamilyId();
    }

    private static int normalizePage(int page) {
        return page < 1 ? 1 : page;
    }

    private static int normalizeSize(int size) {
        if (size < 1) {
            return 20;
        }
        return Math.min(size, 200);
    }
}
