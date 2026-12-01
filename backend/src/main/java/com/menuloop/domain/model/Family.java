package com.menuloop.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * 家庭（契约 {@code 01} §2.2，需求 A02）。
 *
 * <p>规则「家庭范围」：每个用户首版只加入一个家庭，不同家庭数据相互隔离。
 *
 * <p>邀请码规则（A04 / 规则「邀请码管理」）：管理员可重新生成，
 * <b>旧邀请码立即失效</b> —— 靠 {@code invite_code} 上的唯一约束 + 直接覆盖实现。
 */
@Entity
@Table(
        name = "family",
        uniqueConstraints = @UniqueConstraint(name = "uk_family_invite_code", columnNames = "invite_code"),
        indexes = @Index(name = "idx_family_demo", columnList = "is_demo")
)
public class Family extends BaseEntity {

    @Column(name = "name", nullable = false, length = 64)
    private String name;

    /** 6 位大写邀请码，全局唯一。重新生成时直接覆盖，旧码自然失效。 */
    @Column(name = "invite_code", nullable = false, length = 12)
    private String inviteCode;

    /**
     * 是否演示家庭（A07）。
     *
     * <p>演示家庭的写操作可在 {@code POST /api/demo/reset} 时被重置，
     * 种子器也用它做幂等判断（存在即不再插入）。
     */
    @Column(name = "is_demo", nullable = false)
    private boolean demo;

    /** 当前非终态周期 ID；无则为 null。同一家庭同时只允许一个（规则「菜单周期」）。 */
    @Column(name = "current_cycle_id", length = 40)
    private String currentCycleId;

    protected Family() {
    }

    public Family(String name, String inviteCode, boolean demo) {
        this.name = name;
        this.inviteCode = inviteCode;
        this.demo = demo;
    }

    @Override
    protected String prefix() {
        return "f";
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getInviteCode() {
        return inviteCode;
    }

    public void setInviteCode(String inviteCode) {
        this.inviteCode = inviteCode;
    }

    public boolean isDemo() {
        return demo;
    }

    public void setDemo(boolean demo) {
        this.demo = demo;
    }

    public String getCurrentCycleId() {
        return currentCycleId;
    }

    public void setCurrentCycleId(String currentCycleId) {
        this.currentCycleId = currentCycleId;
    }
}
