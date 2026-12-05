package com.menuloop.service;

import com.menuloop.common.ApiException;
import com.menuloop.common.EmailNormalizer;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.model.PasswordResetCode;
import com.menuloop.domain.model.User;
import com.menuloop.repository.PasswordResetCodeRepository;
import com.menuloop.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * 忘记密码（v1.13.0）：发验证码 → 验码 → 改密。
 *
 * <p><b>防枚举（用户裁定）</b>：请求发码时，邮箱不存在也返回成功（实际不发），
 * 响应无法区分「邮箱已注册」与「邮箱不存在」，外部无法探测注册名单。
 *
 * <p><b>码参数（用户裁定：默认值）</b>：
 * 6 位数字、10 分钟有效、连续错 5 次作废、60 秒重发冷却（服务端强制）、
 * 新码生成后旧码立即作废（同一行 upsert）。
 *
 * <p><b>改密约束（用户需求）</b>：验证通过后设置的新密码
 * <b>不得与当前密码相同</b>（与现有 BCrypt 哈希比对）；成功后码立即作废，
 * 前端跳回登录页。
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    /** 验证码有效期（分钟）。 */
    static final Duration CODE_TTL = Duration.ofMinutes(10);

    /** 两次发码之间的最小间隔。 */
    static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);

    /** 连续验证失败达此次数后码作废。 */
    static final int MAX_ATTEMPTS = 5;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final PasswordResetCodeRepository resetCodeRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ResetCodeMailSender mailSender;

    public PasswordResetService(PasswordResetCodeRepository resetCodeRepository,
                                UserRepository userRepository,
                                PasswordEncoder passwordEncoder,
                                ResetCodeMailSender mailSender) {
        this.resetCodeRepository = resetCodeRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.mailSender = mailSender;
    }

    /** 发码请求体。 */
    public record SendCodeRequest(String email) {
    }

    /** 改密请求体。 */
    public record ResetRequest(String email, String code, String newPassword) {
    }

    /**
     * 发送验证码。
     *
     * <p>响应统一 {@code data: null} + 200，无论邮箱是否存在（防枚举）。
     * 60 秒内重复请求抛 {@code 42901}——这一限制同样不暴露邮箱是否存在，
     * 因为冷却状态只在「真的发了码」时推进，未注册邮箱没有行记录、
     * 每次都返回成功但从不进入冷却。这是防枚举的一个已知副作用，
     * 契约已注明（contracts/02 §A-reset）。
     */
    @Transactional
    public void sendCode(SendCodeRequest req) {
        String email = normalized(req.email());
        if (email == null || !email.contains("@")) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS, "Please enter a valid email address");
        }

        OffsetDateTime now = OffsetDateTime.now();
        PasswordResetCode row = resetCodeRepository.findByEmailIgnoreCase(email).orElse(null);

        if (row != null && row.getLastSentAt() != null
                && Duration.between(row.getLastSentAt(), now).compareTo(RESEND_COOLDOWN) < 0
                && !row.isConsumed() && row.getExpiresAt().isAfter(now)) {
            // 只对「有效期内、未消费、仍在冷却」的行限流。
            throw new ApiException(ErrorCode.RESET_CODE_RESEND_TOO_SOON);
        }

        String code = sixDigitCode();
        if (row == null) {
            row = new PasswordResetCode();
            row.setEmail(email);
        }
        row.setCodeHash(passwordEncoder.encode(code));
        row.setAttempts(0);
        row.setConsumed(false);
        row.setExpiresAt(now.plus(CODE_TTL));
        row.setLastSentAt(now);
        resetCodeRepository.save(row);

        // 邮箱不存在时不发信（统一成功，防枚举）；存在才真正投递。
        boolean userExists = userRepository.findByEmailIgnoreCase(email).isPresent();
        if (userExists) {
            mailSender.sendResetCode(email, code);
        } else {
            log.info("[ResetCode] Reset requested for unknown email {} (no mail sent)", email);
        }
    }

    /**
     * 验证码 + 新密码，完成改密。
     *
     * <p>错误码：邮箱/码/新密码缺失 {@code 40001}；码错/过期/超次数 {@code 40009}；
     * 新密码过短 {@code 40003}；新密码与当前密码相同 {@code 40008}；
     * 邮箱不存在 {@code 40009}（与码错误同码，继续防枚举）。
     */
    @Transactional
    public void reset(ResetRequest req) {
        String email = normalized(req.email());
        String code = req.code() == null ? null : req.code().trim();
        String newPassword = req.newPassword();

        if (email == null || code == null || code.isEmpty()
                || newPassword == null || newPassword.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS,
                    "Email, verification code and new password are required");
        }
        if (newPassword.length() < 6) {
            throw new ApiException(ErrorCode.WEAK_PASSWORD);
        }

        PasswordResetCode row = resetCodeRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_RESET_CODE));

        if (row.isConsumed() || row.getExpiresAt().isBefore(OffsetDateTime.now())
                || row.getAttempts() >= MAX_ATTEMPTS) {
            throw new ApiException(ErrorCode.INVALID_RESET_CODE);
        }

        if (!passwordEncoder.matches(code, row.getCodeHash())) {
            row.recordFailedAttempt();
            resetCodeRepository.save(row);
            throw new ApiException(ErrorCode.INVALID_RESET_CODE);
        }

        User user = userRepository.findByEmailIgnoreCase(email)
                // 行存在说明曾真发过码 → 邮箱必然存在；保险兜底同码，不出 5xx。
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_RESET_CODE));

        // 用户需求：新密码不能是「现在忘记了的这个」。
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new ApiException(ErrorCode.RESET_PASSWORD_SAME_AS_OLD);
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(user);

        // 一次性：立即作废，防止同一码二次使用。
        row.setConsumed(true);
        resetCodeRepository.save(row);

        log.info("[ResetCode] Password reset completed for user {}", user.getId());
    }

    /** 6 位数字验证码（密码学随机）。 */
    private static String sixDigitCode() {
        return "%06d".formatted(RANDOM.nextInt(1_000_000));
    }

    /**
     * 委派给共享的 {@link EmailNormalizer}。
     *
     * <p>这里曾是一份本地实现（仅 trim + 小写），与 {@code User#setEmail} 各写一遍。
     * 两处规则必须逐字一致，否则「发码时用的键」与「查用户时用的键」会分叉；
     * 现在两端都只来自 {@link EmailNormalizer}，不存在走偏的可能。
     */
    private static String normalized(String email) {
        return EmailNormalizer.normalize(email);
    }
}
