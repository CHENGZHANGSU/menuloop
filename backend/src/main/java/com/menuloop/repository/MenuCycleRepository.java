package com.menuloop.repository;

import com.menuloop.domain.enums.CycleStatus;
import com.menuloop.domain.model.MenuCycle;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 菜单周期仓储（E01–E10）。 */
public interface MenuCycleRepository extends JpaRepository<MenuCycle, String> {

    /**
     * 家庭当前非终态周期（规则「菜单周期」：同一家庭同时只执行一个）。
     *
     * <p>非终态 = {@code DRAFT / VOTING / SETTLED}。
     */
    Optional<MenuCycle> findFirstByFamilyIdAndStatusInOrderByCreatedAtDesc(
            String familyId, List<CycleStatus> statuses);

    List<MenuCycle> findByFamilyIdOrderByCreatedAtDesc(String familyId);

    /** 到期待结算的周期（懒结算 / 定时任务用，E08）。 */
    List<MenuCycle> findByStatusAndDeadlineBefore(CycleStatus status, OffsetDateTime now);

    List<MenuCycle> findByFamilyIdAndStatus(String familyId, CycleStatus status);

    void deleteByFamilyId(String familyId);
}
