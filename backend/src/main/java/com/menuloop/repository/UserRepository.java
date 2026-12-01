package com.menuloop.repository;

import com.menuloop.domain.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** 用户仓储（A01/A04）。 */
public interface UserRepository extends JpaRepository<User, String> {

    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);

    /**
     * 家庭成员列表。
     *
     * <p><b>必须带 familyId 过滤</b>（A05 / I09 数据隔离）。
     */
    List<User> findByFamilyIdOrderByCreatedAtAsc(String familyId);

    long countByFamilyId(String familyId);

    long countByFamilyIdAndRole(String familyId, com.menuloop.domain.enums.Role role);
}
