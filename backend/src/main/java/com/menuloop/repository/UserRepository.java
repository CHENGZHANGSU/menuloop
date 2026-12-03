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
     * 按邮箱查用户（v1.5.0 新增，支持「用邮箱登录」）。
     *
     * <p>原型 `前端设计/MenuLoop.html` 第 1/2 屏的登录与注册都用 **Email address**，
     * 因此登录必须能按邮箱找到人。
     *
     * <p>返回 {@code Optional} 而非 {@code User}：邮箱在服务层保证唯一
     * （{@code existsByEmail} 拦截），但**没有**加数据库唯一约束——
     * 历史种子数据里邮箱可空，加 NOT NULL/UNIQUE 会与 {@code ddl-auto: update} 冲突。
     * 若查出多条，调用方应视为数据异常而非静默取第一条。
     */
    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    /**
     * 家庭成员列表。
     *
     * <p><b>必须带 familyId 过滤</b>（A05 / I09 数据隔离）。
     */
    List<User> findByFamilyIdOrderByCreatedAtAsc(String familyId);

    long countByFamilyId(String familyId);

    long countByFamilyIdAndRole(String familyId, com.menuloop.domain.enums.Role role);
}
