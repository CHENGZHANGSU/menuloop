package com.menuloop.repository;

import com.menuloop.domain.model.Menu;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** 菜单仓储（F01/F09/F11）。 */
public interface MenuRepository extends JpaRepository<Menu, String> {

    /** 家庭最近确认的菜单（首页 B01 / 「当前菜单」F01）。 */
    Optional<Menu> findFirstByFamilyIdOrderByTargetDateDescCreatedAtDesc(String familyId);

    /** 归属校验：菜单必须属于本家庭，否则视为无权（40301）。 */
    Optional<Menu> findByIdAndFamilyId(String id, String familyId);

    Optional<Menu> findByFamilyIdAndCycleId(String familyId, String cycleId);

    List<Menu> findByFamilyIdOrderByTargetDateDesc(String familyId);

    Page<Menu> findByFamilyIdOrderByTargetDateDesc(String familyId, Pageable pageable);

    void deleteByFamilyId(String familyId);
}
