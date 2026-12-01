package com.menuloop.domain.model;

import com.menuloop.domain.enums.FeedbackReason;
import com.menuloop.domain.enums.VetoType;
import com.menuloop.domain.enums.VoteChoice;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * 投票（契约 {@code 01} §1.8/§1.9，需求 E03/E05/E06）。
 *
 * <p><b>唯一键 {@code (cycle_id, recipe_id, member_id)}</b> 是「同一成员对同一菜品只允许一条有效投票」
 * 的数据库级保证（E03 / I10）。重复提交走 <b>upsert</b>（更新原记录，不新增），
 * 因此天然满足契约的「策略 A 幂等」——重复请求得到同一最终状态而非报错。
 *
 * <p>否决类型对计分的影响（{@code 04} §7）：
 * <ul>
 *   <li>{@code NONE}：按 {@link VoteChoice} 计分</li>
 *   <li>{@code SOFT}：按 {@code NO}（-1）计分，并附原因，进入口味记忆（G 模块）</li>
 *   <li>{@code HARD}：<b>不参与计分</b>，整道菜标记 {@code EXCLUDED_HARD}</li>
 * </ul>
 *
 * <p>注意 {@code HARD} 只是硬性排除的<b>投票来源</b>；
 * 系统级来源（成员过敏/忌口 ∩ 菜品食材）在 {@code 04} §7 独立判定，两者取并集。
 */
@Entity
@Table(
        name = "vote",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_vote_cycle_recipe_member",
                columnNames = {"cycle_id", "recipe_id", "member_id"}),
        indexes = {
                @Index(name = "idx_vote_cycle", columnList = "cycle_id"),
                @Index(name = "idx_vote_cycle_member", columnList = "cycle_id,member_id")
        }
)
public class Vote extends BaseEntity {

    @Column(name = "cycle_id", nullable = false, length = 40)
    private String cycleId;

    @Column(name = "recipe_id", nullable = false, length = 40)
    private String recipeId;

    /** 投票人；参与人数统计按此列去重（{@code 04} §8）。 */
    @Column(name = "member_id", nullable = false, length = 40)
    private String memberId;

    @Enumerated(EnumType.STRING)
    @Column(name = "choice", nullable = false, length = 16)
    private VoteChoice choice;

    @Enumerated(EnumType.STRING)
    @Column(name = "veto_type", nullable = false, length = 16)
    private VetoType vetoType = VetoType.NONE;

    /** 否决/反馈原因，可空（G02）。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "reason", length = 24)
    private FeedbackReason reason;

    protected Vote() {
    }

    public Vote(String cycleId, String recipeId, String memberId,
                VoteChoice choice, VetoType vetoType, FeedbackReason reason) {
        this.cycleId = cycleId;
        this.recipeId = recipeId;
        this.memberId = memberId;
        this.choice = choice;
        this.vetoType = vetoType == null ? VetoType.NONE : vetoType;
        this.reason = reason;
    }

    @Override
    protected String prefix() {
        return "v";
    }

    /** 该票是否把菜品整体排除（{@code 04} §7 {@code voteHard}）。 */
    public boolean isHardVeto() {
        return this.vetoType == VetoType.HARD;
    }

    /**
     * 计入平均分的分值。
     *
     * <p>软否决按 {@code NO} 计分（-1），见 E05 与 {@code 01} §1.9。
     * 硬否决不参与计分，调用前应先用 {@link #isHardVeto()} 拦截。
     */
    public int scoredValue() {
        return switch (this.vetoType) {
            case HARD -> 0;
            case SOFT -> VoteChoice.NO.score();
            case NONE -> this.choice.score();
        };
    }

    public String getCycleId() {
        return cycleId;
    }

    public void setCycleId(String cycleId) {
        this.cycleId = cycleId;
    }

    public String getRecipeId() {
        return recipeId;
    }

    public void setRecipeId(String recipeId) {
        this.recipeId = recipeId;
    }

    public String getMemberId() {
        return memberId;
    }

    public void setMemberId(String memberId) {
        this.memberId = memberId;
    }

    public VoteChoice getChoice() {
        return choice;
    }

    public void setChoice(VoteChoice choice) {
        this.choice = choice;
    }

    public VetoType getVetoType() {
        return vetoType;
    }

    public void setVetoType(VetoType vetoType) {
        this.vetoType = vetoType;
    }

    public FeedbackReason getReason() {
        return reason;
    }

    public void setReason(FeedbackReason reason) {
        this.reason = reason;
    }
}
