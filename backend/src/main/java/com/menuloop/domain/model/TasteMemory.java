package com.menuloop.domain.model;

import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.enums.Rating;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDate;

/**
 * 口味记忆条目（需求 G03/G05/G06/G07，{@code 04} §4/§6）。
 *
 * <p>三类时效（规则「临时偏好」「长期偏好」「反馈规则」）：
 * <table border="1">
 *   <tr><th>type</th><th>activeUntil</th><th>对推荐的影响</th></tr>
 *   <tr><td>TEMPORARY_DISLIKE</td><td>提交 + 14 天</td><td>14 天内降权，之后<b>自动恢复</b>（G05）</td></tr>
 *   <tr><td>LONG_TERM_DISLIKE</td><td>null（长期）</td><td>降权，不强制排除</td></tr>
 *   <tr><td>PERMANENT_RESTRICTION</td><td>null（永久）</td><td>强制过滤（D05/E04）</td></tr>
 * </table>
 *
 * <p><b>关键</b>：临时偏好的过期是<b>读取时判定</b>（{@link #isActiveOn(LocalDate)}），
 * 不依赖定时任务清理。这样「14 天后吃腻惩罚消失」（{@code 04} §16 断言 12）天然成立，
 * 且进程重启/时间跳变都不会出错。
 */
@Entity
@Table(
        name = "taste_memory",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_memory_member_recipe_type",
                columnNames = {"member_id", "recipe_id", "type"}),
        indexes = {
                @Index(name = "idx_mem_family_member", columnList = "family_id,member_id"),
                @Index(name = "idx_mem_recipe", columnList = "recipe_id")
        }
)
public class TasteMemory extends BaseEntity {

    /** 临时吃腻的默认时效天数（规则「临时偏好」：14 天）。 */
    public static final int TEMPORARY_DISLIKE_DAYS = 14;

    @Column(name = "family_id", nullable = false, length = 40)
    private String familyId;

    @Column(name = "member_id", nullable = false, length = 40)
    private String memberId;

    @Column(name = "recipe_id", nullable = false, length = 40)
    private String recipeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 32)
    private MemoryType type;

    /** 触发该记忆的评分（可为 null，例如手动设置的长期不喜欢）。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "rating", length = 16)
    private Rating rating;

    @Column(name = "reason", length = 24)
    private String reason;

    /** 临时偏好的失效日（含当日有效）；长期/永久为 null。 */
    @Column(name = "active_until")
    private LocalDate activeUntil;

    protected TasteMemory() {
    }

    public TasteMemory(String familyId, String memberId, String recipeId,
                       MemoryType type, Rating rating, String reason, LocalDate activeUntil) {
        this.familyId = familyId;
        this.memberId = memberId;
        this.recipeId = recipeId;
        this.type = type;
        this.rating = rating;
        this.reason = reason;
        this.activeUntil = activeUntil;
    }

    /** 构造一条 14 天临时吃腻记忆。 */
    public static TasteMemory temporaryDislike(String familyId, String memberId, String recipeId,
                                               Rating rating, String reason, LocalDate today) {
        return new TasteMemory(familyId, memberId, recipeId, MemoryType.TEMPORARY_DISLIKE,
                rating, reason, today.plusDays(TEMPORARY_DISLIKE_DAYS));
    }

    @Override
    protected String prefix() {
        return "tm";
    }

    /**
     * 该记忆在给定日期是否生效。
     *
     * <p>长期/永久类型恒生效；临时类型比较 {@code activeUntil}（含当日）。
     * <b>14 天后自动不再计入</b>（G05 / 断言 12）。
     */
    public boolean isActiveOn(LocalDate today) {
        if (this.type != MemoryType.TEMPORARY_DISLIKE) {
            return true;
        }
        return this.activeUntil != null && !today.isAfter(this.activeUntil);
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
    }

    public String getMemberId() {
        return memberId;
    }

    public void setMemberId(String memberId) {
        this.memberId = memberId;
    }

    public String getRecipeId() {
        return recipeId;
    }

    public void setRecipeId(String recipeId) {
        this.recipeId = recipeId;
    }

    public MemoryType getType() {
        return type;
    }

    public void setType(MemoryType type) {
        this.type = type;
    }

    public Rating getRating() {
        return rating;
    }

    public void setRating(Rating rating) {
        this.rating = rating;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public LocalDate getActiveUntil() {
        return activeUntil;
    }

    public void setActiveUntil(LocalDate activeUntil) {
        this.activeUntil = activeUntil;
    }
}
