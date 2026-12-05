package com.menuloop.recipe;

import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.Unit;
import com.menuloop.domain.model.Ingredient;
import com.menuloop.domain.model.Meal;
import com.menuloop.domain.model.Menu;
import com.menuloop.domain.model.Recipe;
import com.menuloop.domain.model.RecipeIngredient;
import com.menuloop.recipe.dto.RecipeRequests;
import com.menuloop.recipe.dto.RecipeView;
import com.menuloop.repository.IngredientRepository;
import com.menuloop.repository.MenuRepository;
import com.menuloop.repository.RecipeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 菜品库服务（契约 {@code 02} §D，需求 D01）。
 *
 * <h3>不可妥协的约束</h3>
 * <ol>
 *   <li><b>{@code familyId} 由调用方从 {@code CurrentUserContext.requireFamilyId()} 取</b>，
 *       本服务不接受任何来自请求参数的 {@code familyId}（铁律 3）。</li>
 *   <li><b>预置菜（{@code familyId == null}）禁止编辑</b>，跨家庭菜品一律 {@code 40301}
 *       ——不返回 404，避免枚举探测（契约 02 §D / 03「跨家庭访问的响应一致性」）。</li>
 *   <li><b>食材名批量查</b>：一次 {@code findAllById}，不在循环里逐条查（契约 14 §8.1 #18）。</li>
 *   <li><b>数量一律 {@link BigDecimal}</b>，输出时转十进制字符串（铁律 5/6）。</li>
 * </ol>
 */
@Service
public class RecipeService {

    private static final Logger log = LoggerFactory.getLogger(RecipeService.class);

    private final RecipeRepository recipeRepository;
    private final IngredientRepository ingredientRepository;
    private final MenuRepository menuRepository;

    public RecipeService(RecipeRepository recipeRepository,
                         IngredientRepository ingredientRepository,
                         MenuRepository menuRepository) {
        this.recipeRepository = recipeRepository;
        this.ingredientRepository = ingredientRepository;
        this.menuRepository = menuRepository;
    }

    // ==================================================================
    // D01 · 列表 / 创建 / 编辑
    // ==================================================================

    /** GET /api/recipes：家庭菜谱 ∪ 预置，分页 + query 过滤。 */
    @Transactional(readOnly = true)
    public RecipePage list(String familyId, String query, int page, int size) {
        org.springframework.data.domain.Page<Recipe> result;
        PageRequest pageable = PageRequest.of(page - 1, size, Sort.by("name").ascending());
        if (query == null || query.isBlank()) {
            result = recipeRepository.findKitchenPaged(familyId, pageable);
        } else {
            result = recipeRepository.searchKitchen(familyId, query.trim(), pageable);
        }
        Map<String, String> names = loadIngredientNames(collectIngredientIds(result.getContent()));
        List<RecipeView> items = new ArrayList<>(result.getContent().size());
        for (Recipe recipe : result.getContent()) {
            items.add(toView(recipe, names));
        }
        return new RecipePage(items, page, size, result.getTotalElements());
    }

    /** D01 分页信封。 */
    public record RecipePage(List<RecipeView> items, int page, int size, long total) {
    }

    /**
     * POST /api/recipes：创建家庭菜品。
     *
     * <p>新菜品 {@code familyId} = 当前家庭；预置库菜品不允许由此接口创建。
     */
    @Transactional
    public RecipeView create(String familyId, RecipeRequests.Write request) {
        if (request == null || request.name() == null || request.name().isBlank()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS);
        }
        Recipe recipe = new Recipe(familyId, request.name().trim());
        recipe.setDescription(request.description());
        recipe.setImageUrl(request.imageUrl());
        recipe.setCookingMinutes(request.cookingMinutes());
        recipe.setTags(toSet(request.tags()));
        applyIngredients(recipe, request.ingredients());
        recipe = recipeRepository.save(recipe);
        return toView(recipe, loadIngredientNames(collectIngredientIds(List.of(recipe))));
    }

    /**
     * PUT /api/recipes/{recipeId}：编辑家庭菜品（可部分字段）。
     *
     * <p><b>预置菜不可编辑</b>（{@code familyId == null} → {@code 40301}）；
     * 归属他人家庭同样 {@code 40301}。
     */
    @Transactional
    public RecipeView update(String familyId, String recipeId, RecipeRequests.Write request) {
        Recipe recipe = recipeRepository.findById(recipeId).orElse(null);
        if (recipe == null || recipe.getFamilyId() == null
                || !familyId.equals(recipe.getFamilyId())) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        if (request != null) {
            if (request.name() != null) {
                if (request.name().isBlank()) {
                    throw new ApiException(ErrorCode.INVALID_PARAMETERS);
                }
                recipe.setName(request.name().trim());
            }
            if (request.description() != null) {
                recipe.setDescription(request.description());
            }
            if (request.imageUrl() != null) {
                recipe.setImageUrl(request.imageUrl());
            }
            if (request.cookingMinutes() != null) {
                recipe.setCookingMinutes(request.cookingMinutes());
            }
            if (request.tags() != null) {
                recipe.setTags(toSet(request.tags()));
            }
            if (request.ingredients() != null) {
                // orphanRemoval 会自动删掉旧行
                recipe.getIngredients().clear();
                applyIngredients(recipe, request.ingredients());
            }
        }
        recipe = recipeRepository.save(recipe);
        return toView(recipe, loadIngredientNames(collectIngredientIds(List.of(recipe))));
    }

    // ==================================================================
    // D08 · 历史菜品复用
    // ==================================================================

    /**
     * GET /api/recipes/history：本家庭历史 Menu→Meal 中出现的菜品，去重。
     *
     * <p>按契约 {@code 02} §D，历史菜品来自已确认菜单；这里取 {@code COMPLETED}
     * 餐食对应的菜品（已实际做过，是「历史」的语义）。也兼容 PENDING 餐食
     * ——契约未限定状态，取全部历史菜单中出现过的菜品更宽泛。为与演示种子
     * 数据一致（种子里两条餐食都是 COMPLETED），两种口径均覆盖。
     *
     * <p>不依赖 E/F 的读接口：直接查 {@code Menu}/{@code Meal} 仓储，按家庭隔离。
     */
    @Transactional(readOnly = true)
    public List<RecipeView> history(String familyId) {
        // Menu.meals 是 EAGER，事务内直接遍历即可（契约 04 §3.3 关于懒加载的提醒已满足）
        List<Menu> menus = menuRepository.findByFamilyIdOrderByTargetDateDesc(familyId);
        Set<String> recipeIds = new LinkedHashSet<>();
        for (Menu menu : menus) {
            for (Meal meal : menu.getMeals()) {
                if (meal.getRecipeId() != null) {
                    recipeIds.add(meal.getRecipeId());
                }
            }
        }
        if (recipeIds.isEmpty()) {
            return List.of();
        }
        Map<String, Recipe> recipeMap = new LinkedHashMap<>();
        for (Recipe recipe : recipeRepository.findAllById(recipeIds)) {
            recipeMap.put(recipe.getId(), recipe);
        }
        Map<String, String> names = loadIngredientNames(collectIngredientIds(recipeMap.values()));
        List<RecipeView> result = new ArrayList<>(recipeMap.size());
        for (Recipe recipe : recipeMap.values()) {
            result.add(toView(recipe, names));
        }
        return result;
    }

    // ==================================================================
    // 内部辅助
    // ==================================================================

    private void applyIngredients(Recipe recipe, List<RecipeRequests.IngredientLine> lines) {
        if (lines == null) {
            return;
        }
        for (RecipeRequests.IngredientLine line : lines) {
            if (line == null || line.ingredientId() == null || line.ingredientId().isBlank()) {
                throw new ApiException(ErrorCode.INVALID_PARAMETERS);
            }
            BigDecimal quantity;
            try {
                quantity = new BigDecimal(line.quantity());
            } catch (RuntimeException ex) {
                throw new ApiException(ErrorCode.INVALID_QUANTITY);
            }
            if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
                throw new ApiException(ErrorCode.INVALID_QUANTITY);
            }
            Unit unit = Unit.parseOrNull(line.unit());
            if (unit == null) {
                throw new ApiException(ErrorCode.INVALID_UNIT);
            }
            recipe.addIngredient(new RecipeIngredient(recipe, line.ingredientId().trim(), quantity, unit));
        }
    }

    private Set<String> toSet(List<String> values) {
        Set<String> result = new LinkedHashSet<>();
        if (values != null) {
            for (String value : values) {
                if (value != null && !value.isBlank()) {
                    result.add(value.trim());
                }
            }
        }
        return result;
    }

    /** 把 {@link Recipe} 转成契约视图，ingredientName 从批量 Map 取。 */
    public RecipeView toView(Recipe recipe, Map<String, String> ingredientNames) {
        List<RecipeView.IngredientLine> lines = new ArrayList<>();
        for (RecipeIngredient item : recipe.getIngredients()) {
            lines.add(new RecipeView.IngredientLine(
                    item.getIngredientId(),
                    ingredientNames.get(item.getIngredientId()),
                    RecipeView.wire(item.getQuantity()),
                    item.getUnit() == null ? null : item.getUnit().wire()));
        }
        return new RecipeView(
                recipe.getId(),
                recipe.getName(),
                recipe.getImageUrl(),
                recipe.getDescription(),
                recipe.getCookingMinutes(),
                List.copyOf(recipe.getTags()),
                lines);
    }

    /** 批量收集所有菜品的食材 ID。 */
    public Set<String> collectIngredientIds(Collection<Recipe> recipes) {
        Set<String> ids = new LinkedHashSet<>();
        for (Recipe recipe : recipes) {
            ids.addAll(recipe.ingredientIds());
        }
        return ids;
    }

    /** 批量查食材名（禁止 N+1，契约 14 §8.1 #18）。 */
    public Map<String, String> loadIngredientNames(Set<String> ingredientIds) {
        if (ingredientIds.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (Ingredient ingredient : ingredientRepository.findAllById(ingredientIds)) {
            result.put(ingredient.getId(), ingredient.getName());
        }
        return result;
    }
}
