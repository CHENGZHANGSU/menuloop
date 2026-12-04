package com.menuloop.service;

import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * 验证码邮件发送（v1.13.0）。
 *
 * <p><b>SMTP 凭据全部走环境变量</b>（application.yml 只留占位）：
 * <pre>
 *   SMTP_HOST     例如 smtp.qq.com
 *   SMTP_PORT     例如 465（SSL）或 587（TLS）
 *   SMTP_USERNAME 发件邮箱
 *   SMTP_PASSWORD 授权码（不是邮箱登录密码）
 *   MAIL_FROM     发件人显示地址，缺省取 SMTP_USERNAME
 * </pre>
 *
 * <p><b>降级策略</b>：任一必需变量缺失（{@code mailEnabled=false}）时不发信，
 * 验证码写入后端日志。这样开发/测试环境无需 SMTP 账号即可走通全流程，
 * 生产环境配齐变量即自动切真发。行为对外完全一致（响应相同），
 * 只是码的投递渠道不同。
 */
@Service
public class ResetCodeMailSender {

    private static final Logger log = LoggerFactory.getLogger(ResetCodeMailSender.class);

    private final JavaMailSender mailSender;
    private final boolean mailEnabled;
    private final String from;
    private final String smtpUsername;

    /**
     * 用 {@link ObjectProvider} 而非直接注入：测试环境（src/test/resources/application.yml）
     * 不配 spring.mail.*，Spring 不会创建 JavaMailSender bean。若构造器强依赖它，
     * 整个 Spring 上下文启动失败——所有 266 个集成测试连带崩溃。
     * mailEnabled=false 时本就不发信，缺少 bean 完全无害。
     */
    public ResetCodeMailSender(ObjectProvider<JavaMailSender> mailSenderProvider,
                               @Value("${menuloop.mail.enabled:false}") boolean mailEnabled,
                               @Value("${menuloop.mail.from:}") String from,
                               @Value("${spring.mail.username:}") String smtpUsername) {
        this.mailSender = mailSenderProvider.getIfAvailable();
        this.mailEnabled = mailEnabled;
        this.from = from;
        this.smtpUsername = smtpUsername;
    }

    /**
     * 发送验证码邮件。失败不抛异常——发信失败不能阻断「统一返回成功」的
     * 防枚举语义；错误记日志，用户稍后重发即可。
     *
     * @param to   收件邮箱
     * @param code 6 位数字验证码（明文仅在此处和日志降级路径出现）
     */
    public void sendResetCode(String to, String code) {
        if (!mailEnabled || mailSender == null) {
            log.info("[ResetCode] SMTP not configured; code for {} = {} (dev fallback)", to, code);
            return;
        }
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            // Gmail 要求发件人与认证账号一致；优先 mail.from，其次 SMTP_USERNAME，最后才 to。
            String sender = (from != null && !from.isBlank()) ? from
                    : (smtpUsername != null && !smtpUsername.isBlank()) ? smtpUsername : to;
            helper.setFrom(sender);
            helper.setTo(to);
            helper.setSubject("MenuLoop password reset code");
            helper.setText("""
                    Your MenuLoop password reset code is:

                    %s

                    It expires in 10 minutes. If you did not request this, you can ignore this email.
                    """.formatted(code), false);
            mailSender.send(message);
            log.info("[ResetCode] Sent password reset email to {}", to);
        } catch (Exception ex) {
            // 不抛出：保持与「邮箱不存在时也返回成功」一致的防枚举语义。
            log.error("[ResetCode] Failed to send password reset email to {}", to, ex);
        }
    }
}
