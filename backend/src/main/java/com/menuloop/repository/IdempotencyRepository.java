package com.menuloop.repository;

import com.menuloop.domain.enums.IdempotencyStatus;
import com.menuloop.domain.model.IdempotencyRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Optional;

/** 幂等记录仓储（I10，策略 A）。 */
public interface IdempotencyRepository extends JpaRepository<IdempotencyRecord, String> {

    Optional<IdempotencyRecord> findByFamilyIdAndOperationAndIdemKey(
            String familyId, String operation, String idemKey);

    /**
     * 条件更新：把占位行标记为成功。
     *
     * <p>用 {@code WHERE status = PENDING} 而不是先读后写，是为了让「抢占成功」
     * 这件事由数据库原子判定 —— 只有真正持有占位行的线程才能写入快照。
     *
     * @return 1 = 本次更新成功；0 = 已被别人更新（不该发生，说明占位失效）
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE IdempotencyRecord r
               SET r.status = com.menuloop.domain.enums.IdempotencyStatus.SUCCESS,
                   r.responseJson = :responseJson,
                   r.updatedAt = :now
             WHERE r.familyId = :familyId
               AND r.operation = :operation
               AND r.idemKey = :idemKey
               AND r.status = com.menuloop.domain.enums.IdempotencyStatus.PENDING
            """)
    int markSuccessIfPending(@Param("familyId") String familyId,
                             @Param("operation") String operation,
                             @Param("idemKey") String idemKey,
                             @Param("responseJson") String responseJson,
                             @Param("now") OffsetDateTime now);

    /** 释放占位（业务失败时调用，允许用户重试）。 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            DELETE FROM IdempotencyRecord r
             WHERE r.familyId = :familyId
               AND r.operation = :operation
               AND r.idemKey = :idemKey
               AND r.status = com.menuloop.domain.enums.IdempotencyStatus.PENDING
            """)
    int releasePending(@Param("familyId") String familyId,
                       @Param("operation") String operation,
                       @Param("idemKey") String idemKey);

    /** TTL 清理：删除已过期的快照。 */
    @Modifying
    @Query("DELETE FROM IdempotencyRecord r WHERE r.expiresAt < :now")
    int deleteExpired(@Param("now") OffsetDateTime now);

    /** 统计指定状态的记录数（供测试与运维观测）。 */
    long countByStatus(IdempotencyStatus status);

    void deleteByFamilyId(String familyId);
}
