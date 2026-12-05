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
     * <p><b>唯一性</b>：v1.5.1 起 {@code app_user} 上有 {@code uk_user_email} 唯一约束
     * （已在生产库 {@code pg_constraint} 中确认：{@code [u] uk_user_email :: UNIQUE (email)}），
     * 配合 {@code User#setEmail} 的归一化（{@link com.menuloop.common.EmailNormalizer}），
     * 同一信箱不可能落两行。{@code email} 列可空（username 通道的老账号没有邮箱），
     * 多个 {@code NULL} 按 SQL 语义互不相等，因此可以共存。
     *
     * <p>返回 {@code Optional} 是接口形状，不是「可能查到多条」的意思：
     * 唯一约束保证至多一行。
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
