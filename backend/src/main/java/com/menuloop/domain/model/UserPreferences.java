package com.menuloop.domain.model;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 成员饮食偏好（契约 {@code 01} §2.3，需求 A06）。
 *
 * <p><b>硬性过滤输入</b>：{@code allergies} + {@code longTermAvoids} 直接喂给
 * D05（候选过滤）与 E04（硬性否决，{@code 04} §7 的 {@code hardForbidden}）。
 *
 * <p>需区分两类（规则「长期偏好」）：
 * <ul>
 *   <li><b>永久限制</b>（过敏 / 长期忌口）：由成员主动设置与解除，<b>强制过滤</b></li>
 *   <li><b>普通口味偏好</b>（{@code tasteTags} / {@code favoriteIngredients}）：
 *       仅影响推荐权重，<b>不强制排除</b></li>
 * </ul>
 *
 * <p>存储：每个 userId 至多一条记录；集合字段用 element collection 存字符串 ID。
 */
@Entity
@Table(name = "user_preferences")
public class UserPreferences extends BaseEntity {

    /** 成员 ID（同时也是 {@code User.id}）。 */
    @Column(name = "member_id", nullable = false, length = 40, unique = true)
    private String memberId;

    /** 口味标签，如 MILD / LESS_OIL。仅影响权重。 */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_pref_taste_tags", joinColumns = @JoinColumn(name = "pref_id"))
    @Column(name = "tag", length = 32)
    private Set<String> tasteTags = new LinkedHashSet<>();

    /** 喜欢的食材 ID 集合。仅影响权重。 */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_pref_favorite_ingredients", joinColumns = @JoinColumn(name = "pref_id"))
    @Column(name = "ingredient_id", length = 40)
    private Set<String> favoriteIngredients = new LinkedHashSet<>();

    /** <b>过敏食材 ID 集合 —— 硬性过滤输入</b>，命中即从候选中剔除。 */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_pref_allergies", joinColumns = @JoinColumn(name = "pref_id"))
    @Column(name = "ingredient_id", length = 40)
    private Set<String> allergies = new LinkedHashSet<>();

    /** <b>长期忌口食材 ID 集合 —— 硬性过滤输入</b>，命中即从候选中剔除。 */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_pref_long_term_avoids", joinColumns = @JoinColumn(name = "pref_id"))
    @Column(name = "ingredient_id", length = 40)
    private Set<String> longTermAvoids = new LinkedHashSet<>();

    protected UserPreferences() {
    }

    public UserPreferences(String memberId) {
        this.memberId = memberId;
    }

    @Override
    protected String prefix() {
        return "up";
    }

    /**
     * 硬性禁止食材 = 过敏 ∪ 长期忌口。
     *
     * <p>这是 {@code 04} §7 {@code hardForbidden} 的单成员贡献项。
     */
    public Set<String> hardForbiddenIngredients() {
        Set<String> all = new LinkedHashSet<>(allergies);
        all.addAll(longTermAvoids);
        return all;
    }

    public String getMemberId() {
        return memberId;
    }

    public void setMemberId(String memberId) {
        this.memberId = memberId;
    }

    public Set<String> getTasteTags() {
        return tasteTags;
    }

    public void setTasteTags(Set<String> tasteTags) {
        this.tasteTags = tasteTags == null ? new LinkedHashSet<>() : tasteTags;
    }

    public Set<String> getFavoriteIngredients() {
        return favoriteIngredients;
    }

    public void setFavoriteIngredients(Set<String> favoriteIngredients) {
        this.favoriteIngredients = favoriteIngredients == null ? new LinkedHashSet<>() : favoriteIngredients;
    }

    public Set<String> getAllergies() {
        return allergies;
    }

    public void setAllergies(Set<String> allergies) {
        this.allergies = allergies == null ? new LinkedHashSet<>() : allergies;
    }

    public Set<String> getLongTermAvoids() {
        return longTermAvoids;
    }

    public void setLongTermAvoids(Set<String> longTermAvoids) {
        this.longTermAvoids = longTermAvoids == null ? new LinkedHashSet<>() : longTermAvoids;
    }
}
