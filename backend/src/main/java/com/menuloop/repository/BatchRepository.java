package com.menuloop.repository;

import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.model.Batch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 库存批次仓储（C01–C06）。 */
public interface BatchRepository extends JpaRepository<Batch, String> {

    /**
     * 可用库存池（{@code 04} §2 {@code availableBatches}）。
     *
     * <p><b>铁律</b>：只取 {@code state = ACTIVE}、{@code quantity > 0} 且未过期
     * （{@code expiryDate >= today}）的批次，按到期日升序（FIFO）。
     * {@code EXPIRED} 与非 ACTIVE 批次<b>永不</b>进入此池。
     *
     * <p>调用方须传入服务器当前日期，禁止使用客户端时间。
     */
    @Query("""
            SELECT b FROM Batch b
            WHERE b.familyId = :familyId
              AND b.state = com.menuloop.domain.enums.BatchState.ACTIVE
              AND b.quantity > 0
              AND b.expiryDate >= :today
            ORDER BY b.expiryDate ASC, b.id ASC
            """)
    List<Batch> findAvailablePool(@Param("familyId") String familyId, @Param("today") LocalDate today);

    /** 指定食材的可用批次（F08 扣减用，FIFO）。 */
    @Query("""
            SELECT b FROM Batch b
            WHERE b.familyId = :familyId
              AND b.ingredientId = :ingredientId
              AND b.state = com.menuloop.domain.enums.BatchState.ACTIVE
              AND b.quantity > 0
              AND b.expiryDate >= :today
            ORDER BY b.expiryDate ASC, b.id ASC
            """)
    List<Batch> findAvailableByIngredient(@Param("familyId") String familyId,
                                          @Param("ingredientId") String ingredientId,
                                          @Param("today") LocalDate today);

    /** 家庭全部批次（含过期的），按到期日升序 —— 清仓看板 C05 用。 */
    List<Batch> findByFamilyIdOrderByExpiryDateAsc(String familyId);

    /** 家庭内按状态取批次（C05 分组、软删除过滤）。 */
    List<Batch> findByFamilyIdAndStateOrderByExpiryDateAsc(String familyId, BatchState state);

    /** 家庭内某食材的批次（含非 ACTIVE），用于修改/软删除时的归属校验。 */
    List<Batch> findByFamilyIdAndIngredientId(String familyId, String ingredientId);

    /** 库存总量 = 各未耗尽批次数量之和（C03）。 */
    @Query("""
            SELECT COALESCE(SUM(b.quantity), 0) FROM Batch b
            WHERE b.familyId = :familyId AND b.ingredientId = :ingredientId
              AND b.state = com.menuloop.domain.enums.BatchState.ACTIVE
            """)
    BigDecimal sumActiveQuantity(@Param("familyId") String familyId,
                                 @Param("ingredientId") String ingredientId);

    /** 演示数据重置（A07）。 */
    void deleteByFamilyId(String familyId);
}
