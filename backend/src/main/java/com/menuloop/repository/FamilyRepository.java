package com.menuloop.repository;

import com.menuloop.domain.model.Family;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** 家庭仓储（A02）。 */
public interface FamilyRepository extends JpaRepository<Family, String> {

    Optional<Family> findByInviteCode(String inviteCode);

    boolean existsByInviteCode(String inviteCode);

    /** 演示家庭存在性 —— 种子器幂等判断（A07 / 契约 08 §3.3）。 */
    Optional<Family> findFirstByDemoTrue();
}
