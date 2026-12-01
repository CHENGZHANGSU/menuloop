package com.menuloop.domain.model;

import com.menuloop.domain.enums.IdempotencyStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.OffsetDateTime;

/**
 * 幂等记录（需求 I10，契约 {@code 03 §幂等策略} 策略 A）。
 *
 * <p>唯一键 {@code (family_id, operation, idem_key)} 是并发安全的<b>基础</b>：
 * 它保证同一个 key 在库里只能有一行，从而只有一个请求能「抢到」执行权。
 *
 * <h3>为什么有 {@code status} 字段</h3>
 * 契约 v1.3 的伪代码是「先查记录 → 没有就执行业务 → 再写快照」。
 * 这在<b>并发</b>下有致命漏洞：
 * <pre>
 * 线程 A: 查 → 无记录
 * 线程 B: 查 → 无记录          ← 两个线程都进来了
 * 线程 A: 扣库存 3 份
 * 线程 B: 扣库存 3 份          ← 库存被扣了两次，验收项直接失败
 * 线程 A: 写快照（成功）
 * 线程 B: 写快照 → 唯一约束冲突 → 捕获后回查 A 的结果返回
 * </pre>
 * 捕获冲突只能让 B「不报错」，<b>但副作用已经发生两次</b>，这正是
 * 验收项「重复提交不会造成重复入库或库存扣减」要防的。
 *
 * <p>所以必须「先占位、再执行」：靠唯一索引抢到 {@link IdempotencyStatus#PENDING}
 * 占位行的一方才有权执行；抢不到的一方等待别人的结果，<b>绝不重复执行</b>。
 */
@Entity
@Table(
        name = "idempotency_record",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_idem_family_op_key",
                columnNames = {"family_id", "operation", "idem_key"}),
        indexes = @Index(name = "idx_idem_expires", columnList = "expires_at")
)
public class IdempotencyRecord extends BaseEntity {

    @Column(name = "family_id", nullable = false, length = 40)
    private String familyId;

    /** 操作标识，取自 {@link com.menuloop.service.IdempotencyService} 的常量。 */
    @Column(name = "operation", nullable = false, length = 48)
    private String operation;

    /** 客户端幂等键。 */
    @Column(name = "idem_key", nullable = false, length = 128)
    private String idemKey;

    /** 见 {@link IdempotencyStatus}：PENDING = 执行中，SUCCESS = 已完成可复用。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private IdempotencyStatus status = IdempotencyStatus.PENDING;

    /** 首次执行的响应快照（JSON），仅在 SUCCESS 时非空。 */
    @Column(name = "response_json", length = 8000)
    private String responseJson;

    /** 快照过期时间；超过后视为全新 key，允许重新执行。 */
    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    protected IdempotencyRecord() {
    }

    public IdempotencyRecord(String familyId, String operation, String idemKey,
                             String responseJson, OffsetDateTime expiresAt) {
        this.familyId = familyId;
        this.operation = operation;
        this.idemKey = idemKey;
        this.responseJson = responseJson;
        this.expiresAt = expiresAt;
        // 直接构造带快照的记录视为已完成（仅供测试/运维补数据使用）
        this.status = responseJson == null ? IdempotencyStatus.PENDING : IdempotencyStatus.SUCCESS;
    }

    /** 创建一个「占位」记录：抢到执行权的标记行。 */
    public static IdempotencyRecord pending(String familyId, String operation,
                                            String idemKey, OffsetDateTime expiresAt) {
        IdempotencyRecord record = new IdempotencyRecord(
                familyId, operation, idemKey, null, expiresAt);
        record.status = IdempotencyStatus.PENDING;
        return record;
    }

    @Override
    protected String prefix() {
        return "idem";
    }

    /** 是否已是可复用的成功结果。 */
    public boolean isSuccess() {
        return this.status == IdempotencyStatus.SUCCESS;
    }

    /** 标记成功并写入快照。 */
    public void markSuccess(String responseJson) {
        this.status = IdempotencyStatus.SUCCESS;
        this.responseJson = responseJson;
    }

    /** 是否已过期（过期后视为全新 key）。 */
    public boolean isExpired() {
        return OffsetDateTime.now().isAfter(this.expiresAt);
    }

    /**
     * 占位行是否「陈旧」——即持有者可能已崩溃、永远不会来标记成功。
     *
     * <p>若不做这个判断，进程在执行业务途中被杀，该 key 会被永久占住，
     * 用户重试全部卡死在等待上，直到 24 小时 TTL 到期。
     */
    public boolean isStalePending(OffsetDateTime now, java.time.Duration staleAfter) {
        return this.status == IdempotencyStatus.PENDING
                && getCreatedAt() != null
                && getCreatedAt().plus(staleAfter).isBefore(now);
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
    }

    public String getOperation() {
        return operation;
    }

    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getIdemKey() {
        return idemKey;
    }

    public void setIdemKey(String idemKey) {
        this.idemKey = idemKey;
    }

    public IdempotencyStatus getStatus() {
        return status;
    }

    public void setStatus(IdempotencyStatus status) {
        this.status = status;
    }

    public String getResponseJson() {
        return responseJson;
    }

    public void setResponseJson(String responseJson) {
        this.responseJson = responseJson;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }
}
