package com.menuloop.domain.model;

import com.menuloop.common.EmailNormalizer;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;

/**
 * 忘记密码验证码（契约 v1.13.0，需求：忘记密码）。
 *
 * <p>设计要点：
 * <ul>
 *   <li><b>每邮箱一行（active 行）</b>：发出新码时 upsert 同一行，旧码天然作废。
 *       简单、可查询「上次发送时间」以实现 60 秒重发冷却，且不会堆积历史行。</li>
 *   <li>{@code codeHash} 存 BCrypt 摘要而非明文——验证码等价于一次性凭据，
 *       库泄露时不能被直接读出。</li>
 *   <li>{@code attempts} 记录连续错误次数，达上限后码作废（防暴力枚举）。</li>
 *   <li>{@code consumed} 标记已成功使用，防止同一码二次使用（一次性）。</li>
 *   <li>邮箱统一小写存储，与 {@link User#setEmail} 的归一化规则一致。</li>
 * </ul>
 *
 * <p>为什么用数据库而不是内存 Map：部署在 Neon（持久库）后重启不丢码、
 * 多实例部署时状态共享；H2 测试库同理可用。
 */
@Entity
@Table(name = "password_reset_code", indexes = {
        @Index(name = "idx_prc_email", columnList = "email")
})
public class PasswordResetCode extends BaseEntity {

    /** 目标邮箱（小写归一化，唯一 active 行）。 */
    @Column(name = "email", nullable = false, length = 128, unique = true)
    private String email;

    /** BCrypt 摘要（6 位数字码）。绝不返回明文。 */
    @Column(name = "code_hash", nullable = false, length = 60)
    private String codeHash;

    /** 连续验证失败次数，达 {@code MAX_ATTEMPTS} 后码作废。 */
    @Column(name = "attempts", nullable = false)
    private int attempts = 0;

    /** 已被成功使用（一次性凭据，不可复用）。 */
    @Column(name = "consumed", nullable = false)
    private boolean consumed = false;

    /** 码过期时间。 */
    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    /** 上次发送时间（60 秒重发冷却的判定依据）。 */
    @Column(name = "last_sent_at", nullable = false)
    private OffsetDateTime lastSentAt;

    public PasswordResetCode() {
    }

    @Override
    protected String prefix() {
        return "prc";
    }

    public String getEmail() {
        return email;
    }

    /**
     * 邮箱写入时走 {@link EmailNormalizer} 的共享归一化，与 {@code User#setEmail} 完全一致。
     *
     * <p>必须一致：验证码按邮箱查找（{@code findByEmailIgnoreCase}），
     * 若这里与用户表的折叠规则不同，就会出现「码能发出、验不过」的裂缝。
     */
    public void setEmail(String email) {
        this.email = EmailNormalizer.normalize(email);
    }

    public String getCodeHash() {
        return codeHash;
    }

    public void setCodeHash(String codeHash) {
        this.codeHash = codeHash;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    /** 记一次失败尝试并返回累计次数。 */
    public int recordFailedAttempt() {
        return ++this.attempts;
    }

    public boolean isConsumed() {
        return consumed;
    }

    public void setConsumed(boolean consumed) {
        this.consumed = consumed;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(OffsetDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public OffsetDateTime getLastSentAt() {
        return lastSentAt;
    }

    public void setLastSentAt(OffsetDateTime lastSentAt) {
        this.lastSentAt = lastSentAt;
    }
}
