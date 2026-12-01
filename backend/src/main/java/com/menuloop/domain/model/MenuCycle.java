package com.menuloop.domain.model;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 菜单周期（契约 {@code 01} §2.7，需求 E01）。
 *
 * <p>状态机：{@code DRAFT → VOTING → SETTLED → CONFIRMED / RESTARTED}。
 * 同一家庭同时只能有一个非终态周期（规则「菜单周期」）。
 *
 * <p><b>投票截止以服务器时间为准</b>（规则「投票截止」）：
 * 只在服务端比较 {@code deadline} 与 {@link OffsetDateTime#now()}，绝不信任客户端时间。
 */
@Entity
@Table(
        name = "menu_cycle",
        indexes = {
                @Index(name = "idx_cycle_family_status", columnList = "family_id,status"),
                @Index(name = "idx_cycle_deadline", columnList = "deadline")
        }
)
public class MenuCycle extends BaseEntity {

    @Column(name = "family_id", nullable = false, length = 40)
    private String familyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private com.menuloop.domain.enums.CycleStatus status;

    @Column(name = "target_date", nullable = false)
    private LocalDate targetDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "meal_type", nullable = false, length = 16)
    private com.menuloop.domain.enums.MealType mealType;

    /** 用餐成员 ID 集合；投票门槛的分母（{@code 04} §8 {@code memberCount}）。 */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "cycle_member", joinColumns = @JoinColumn(name = "cycle_id"))
    @Column(name = "user_id", length = 40)
    private Set<String> memberIds = new LinkedHashSet<>();

    /** 候选菜品 ID 集合；共识统计的遍历范围（{@code 04} §7）。 */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "cycle_candidate", joinColumns = @JoinColumn(name = "cycle_id"))
    @Column(name = "recipe_id", length = 40)
    private Set<String> candidateRecipeIds = new LinkedHashSet<>();

    @Column(name = "deadline", nullable = false)
    private OffsetDateTime deadline;

    /** 重新发起时指向的新周期（E10）。 */
    @Column(name = "restarted_to_cycle_id", length = 40)
    private String restartedToCycleId;

    /** 乐观锁：并发投票/结算冲突时快速失败（I10）。 */
    @jakarta.persistence.Version
    @Column(name = "version", nullable = false)
    private long version;

    protected MenuCycle() {
    }

    public MenuCycle(String familyId, LocalDate targetDate,
                     com.menuloop.domain.enums.MealType mealType, OffsetDateTime deadline) {
        this.familyId = familyId;
        this.targetDate = targetDate;
        this.mealType = mealType;
        this.deadline = deadline;
        this.status = com.menuloop.domain.enums.CycleStatus.DRAFT;
    }

    @Override
    protected String prefix() {
        return "c";
    }

    /**
     * 投票是否已截止（<b>仅用服务器时间</b>，规则「投票截止」）。
     *
     * <p>截止后禁止投票/改票 → {@code 40902}。
     */
    public boolean isVotingClosed() {
        return !OffsetDateTime.now().isBefore(this.deadline);
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
    }

    public com.menuloop.domain.enums.CycleStatus getStatus() {
        return status;
    }

    public void setStatus(com.menuloop.domain.enums.CycleStatus status) {
        this.status = status;
    }

    public LocalDate getTargetDate() {
        return targetDate;
    }

    public void setTargetDate(LocalDate targetDate) {
        this.targetDate = targetDate;
    }

    public com.menuloop.domain.enums.MealType getMealType() {
        return mealType;
    }

    public void setMealType(com.menuloop.domain.enums.MealType mealType) {
        this.mealType = mealType;
    }

    public Set<String> getMemberIds() {
        return memberIds;
    }

    public void setMemberIds(Set<String> memberIds) {
        this.memberIds = memberIds == null ? new LinkedHashSet<>() : memberIds;
    }

    public Set<String> getCandidateRecipeIds() {
        return candidateRecipeIds;
    }

    public void setCandidateRecipeIds(Set<String> candidateRecipeIds) {
        this.candidateRecipeIds = candidateRecipeIds == null ? new LinkedHashSet<>() : candidateRecipeIds;
    }

    public OffsetDateTime getDeadline() {
        return deadline;
    }

    public void setDeadline(OffsetDateTime deadline) {
        this.deadline = deadline;
    }

    public String getRestartedToCycleId() {
        return restartedToCycleId;
    }

    public void setRestartedToCycleId(String restartedToCycleId) {
        this.restartedToCycleId = restartedToCycleId;
    }

    public long getVersion() {
        return version;
    }
}
