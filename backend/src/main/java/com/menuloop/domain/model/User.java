package com.menuloop.domain.model;

import com.menuloop.domain.enums.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Index;

import java.util.Locale;

/**
 * 用户（契约 {@code 01} §2.1，需求 A01）。
 *
 * <p><b>安全约束</b>（I09）：
 * <ul>
 *   <li>{@code passwordHash} 存 BCrypt 摘要，<b>绝不外泄</b> —— 所有对外响应走 DTO，不返回实体</li>
 *   <li>{@code familyId} / {@code role} 是授权判定的唯一依据，由服务端从 token 解析后回查，
 *       不信任任何前端传参</li>
 * </ul>
 *
 * <p>注册后 {@code familyId} 与 {@code role} 均为 {@code null}（尚未加入家庭），
 * 此时 {@code GET /api/auth/me} 必须显式输出 {@code "familyId": null, "role": null}
 * —— 前端路由守卫靠它判断是否需要跳 /setup（契约 {@code 05} §7）。
 *
 * <h3>邮箱唯一性（v1.5.1 修复）</h3>
 *
 * 契约 {@code 03} 要求邮箱「<b>全库唯一且忽略大小写</b>」。v1.5.0 只在服务层用
 * {@code existsByEmailIgnoreCase} 做预检，<b>数据库上没有唯一约束</b>，
 * 因此并发注册同一邮箱的不同大小写变体可以建出多条记录
 * （实测：4 个线程写 {@code Probe@dup.test / probe@dup.test / ...} 全部 201，落 4 行）。
 * 落多行之后 {@code findByEmailIgnoreCase} 返回的是 {@code Optional} 却会有多个候选，
 * 邮箱登录的行为变成「看数据库返回哪一条」。
 *
 * <p>现在的两层防护：
 * <ol>
 *   <li>{@link #setEmail} 把邮箱<b>统一归一化为小写</b>（于是「忽略大小写唯一」
 *       退化成普通唯一，唯一约束才有意义）；</li>
 *   <li>{@code uk_user_email} 唯一约束在数据库层兜住并发。</li>
 * </ol>
 *
 * <p><b>为什么这里允许多个 {@code NULL}</b>：{@code email} 对用户名通道的老账号可空，
 * H2 与 PostgreSQL 的唯一约束都<b>不</b>把 {@code NULL} 视为彼此相等，
 * 因此多个 {@code NULL} 可以共存，不影响历史数据与 username 通道注册（已实测）。
 */
@Entity
@Table(
        name = "app_user",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_user_username", columnNames = "username"),
                @UniqueConstraint(name = "uk_user_email", columnNames = "email")
        },
        indexes = {
                @Index(name = "idx_user_family", columnList = "family_id"),
                @Index(name = "idx_user_email", columnList = "email")
        }
)
public class User extends BaseEntity {

    /** 登录名，3–32 字符，字母数字下划线（契约 {@code 03} 校验表）。 */
    @Column(name = "username", nullable = false, length = 32)
    private String username;

    /** BCrypt 摘要，长度 60。绝不返回给客户端。 */
    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    /** 显示名，1–32 字符。 */
    @Column(name = "nickname", nullable = false, length = 32)
    private String nickname;

    /** 邮箱，可空（username 通道的老账号没有邮箱）。存储时统一归一化为小写。 */
    @Column(name = "email", length = 128)
    private String email;

    /**
     * 头像 data URL（压缩后的 JPEG/PNG，约 256px / ≤200KB），可空。
     * 不存文件、不依赖对象存储：随数据库备份，部署不丢。
     */
    @Column(name = "avatar_url", length = 300000)
    private String avatarUrl;

    /** 所属家庭；未加入时为 null。跨家庭隔离的强制过滤键。 */
    @Column(name = "family_id", length = 40)
    private String familyId;

    /** 家庭内角色；未加入家庭时为 null。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "role", length = 16)
    private Role role;

    protected User() {
        // JPA 需要无参构造
    }

    public User(String username, String passwordHash, String nickname) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.nickname = nickname;
    }

    @Override
    protected String prefix() {
        return "u";
    }

    /** 是否已加入家庭。未加入时只有创建/加入家庭接口可用。 */
    public boolean hasFamily() {
        return this.familyId != null && !this.familyId.isBlank();
    }

    public boolean isAdmin() {
        return this.role == Role.ADMIN;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getNickname() {
        return nickname;
    }

    public void setNickname(String nickname) {
        this.nickname = nickname;
    }

    public String getEmail() {
        return email;
    }

    /**
     * 设置邮箱，<b>统一归一化为小写</b>。
     *
     * <p>契约 {@code 03} 要求邮箱「全库唯一且忽略大小写」。只要存储侧不归一化，
     * {@code UNIQUE(email)} 就挡不住 {@code A@x.com} 与 {@code a@x.com} 并存
     * （数据库唯一约束是大小写敏感的）。归一化之后，「忽略大小写唯一」与
     * 「普通唯一」等价，索引才真正生效，而且不必依赖各数据库的
     * {@code CITEXT} 或函数索引——H2 与 PostgreSQL 行为一致。
     *
     * <p>用 {@link Locale#ROOT} 而不是默认 locale：土耳其语环境下
     * {@code "I".toLowerCase()} 会得到无点的 {@code "ı"}，会把 {@code USER@X.COM}
     * 变成 {@code user@x.com} 之外的怪值，导致「同一邮箱查不到」。
     */
    public void setEmail(String email) {
        if (email == null) {
            this.email = null;
            return;
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        this.email = normalized.isEmpty() ? null : normalized;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public void setAvatarUrl(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }
}
