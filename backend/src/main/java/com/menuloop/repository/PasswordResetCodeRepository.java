package com.menuloop.repository;

import com.menuloop.domain.model.PasswordResetCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * 忘记密码验证码仓库（v1.13.0）。
 *
 * <p>每邮箱一行（{@code email} 唯一约束），发新码即覆盖旧行。
 */
public interface PasswordResetCodeRepository extends JpaRepository<PasswordResetCode, String> {

    Optional<PasswordResetCode> findByEmailIgnoreCase(String email);
}
