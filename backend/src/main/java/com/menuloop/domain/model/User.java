package com.menuloop.domain.model;

import com.menuloop.domain.enums.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Index;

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
 */
@Entity
@Table(
        name = "app_user",
        uniqueConstraints = @UniqueConstraint(name = "uk_user_username", columnNames = "username"),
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

    /** 邮箱，可空（注册接口不要求）。 */
    @Column(name = "email", length = 128)
    private String email;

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

    public void setEmail(String email) {
        this.email = email;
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
