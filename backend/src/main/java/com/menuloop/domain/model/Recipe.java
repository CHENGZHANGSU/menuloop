package com.menuloop.domain.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 菜品（契约 {@code 01} §2.5，需求 D01）。
 *
 * <p>{@code familyId} 为 {@code null} 表示<b>预置菜品库</b>（全局共享），
 * 否则为某家庭自建。候选生成时 {@code recipes(familyId) ∪ presetRecipes}（{@code 04} §3）。
 */
@Entity
@Table(
        name = "recipe",
        indexes = {
                @Index(name = "idx_recipe_family", columnList = "family_id"),
                @Index(name = "idx_recipe_name", columnList = "name")
        }
)
public class Recipe extends BaseEntity {

    /** 所属家庭；{@code null} = 预置库菜品。 */
    @Column(name = "family_id", length = 40)
    private String familyId;

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    @Column(name = "image_url", length = 512)
    private String imageUrl;

    @Column(name = "description", length = 512)
    private String description;

    /** 口味标签，如 MILD / SPICY。仅影响推荐权重。 */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "recipe_tag", joinColumns = @JoinColumn(name = "recipe_id"))
    @Column(name = "tag", length = 32)
    private Set<String> tags = new LinkedHashSet<>();

    /** 配方项；D05 的硬性过滤与 F02 的采购计算都基于它。 */
    @OneToMany(mappedBy = "recipe", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("id ASC")
    private List<RecipeIngredient> ingredients = new ArrayList<>();

    /** 预计烹饪分钟数，供 {@code scene=QUICK} 加权（{@code 04} §3 ④）。 */
    @Column(name = "cooking_minutes")
    private Integer cookingMinutes;

    /** 是否预置菜品（{@code familyId} 为 null 时为 true）。 */
    @Column(name = "preset", nullable = false)
    private boolean preset;

    protected Recipe() {
    }

    public Recipe(String familyId, String name) {
        this.familyId = familyId;
        this.preset = familyId == null;
        this.name = name;
    }

    @Override
    protected String prefix() {
        return "r";
    }

    /** 该菜品所需的全部食材主数据 ID —— D05 / {@code 04} §7 {@code recipeIngredientIds}。 */
    public Set<String> ingredientIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (RecipeIngredient ri : ingredients) {
            ids.add(ri.getIngredientId());
        }
        return ids;
    }

    public void addIngredient(RecipeIngredient item) {
        item.setRecipe(this);
        this.ingredients.add(item);
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
        this.preset = (familyId == null);
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Set<String> getTags() {
        return tags;
    }

    public void setTags(Set<String> tags) {
        this.tags = tags == null ? new LinkedHashSet<>() : tags;
    }

    public List<RecipeIngredient> getIngredients() {
        return ingredients;
    }

    public void setIngredients(List<RecipeIngredient> ingredients) {
        this.ingredients = ingredients == null ? new ArrayList<>() : ingredients;
    }

    public Integer getCookingMinutes() {
        return cookingMinutes;
    }

    public void setCookingMinutes(Integer cookingMinutes) {
        this.cookingMinutes = cookingMinutes;
    }

    public boolean isPreset() {
        return preset;
    }

    public void setPreset(boolean preset) {
        this.preset = preset;
    }
}
