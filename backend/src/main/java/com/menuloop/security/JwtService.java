package com.menuloop.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Date;

/**
 * JWT 签发与校验（需求 A01 / I09）。
 *
 * <p>token 载荷只放 {@code sub}（userId）。<b>不放 familyId 与 role</b>：
 * 家庭归属会变化（加入/移除成员），把授权信息烙进 token 会导致
 * 「被移除的成员在 token 过期前仍能访问」的越权漏洞。
 * 每次请求都回库查最新的 familyId/role —— 见 {@link AuthInterceptor}。
 */
@Component
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    private final String secret;
    private final long ttlHours;
    private SecretKey key;

    public JwtService(@Value("${menuloop.jwt.secret:}") String secret,
                      @Value("${menuloop.jwt.ttl-hours:168}") long ttlHours) {
        this.secret = secret;
        this.ttlHours = ttlHours;
    }

    @PostConstruct
    void init() {
        String effective = (secret == null || secret.isBlank()) ? null : secret;
        if (effective == null) {
            // 未配置密钥时用进程级随机密钥：安全（不可预测），代价是重启后旧 token 失效。
            // 演示环境每次启动本来就会重建 H2 数据，token 失效反而是正确行为。
            byte[] random = new byte[32];
            new java.security.SecureRandom().nextBytes(random);
            this.key = Keys.hmacShaKeyFor(random);
            log.warn("[JwtService] menuloop.jwt.secret 未配置，已生成进程级随机密钥；"
                    + "重启后所有 token 失效。生产环境请配置 MENULOOP_JWT_SECRET。");
            return;
        }
        byte[] bytes = effective.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException(
                    "menuloop.jwt.secret must be at least 32 bytes for HS256");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
    }

    /** 签发 token。 */
    public String issue(String userId) {
        Date now = new Date();
        Date exp = new Date(now.getTime() + ttlHours * 3600_000L);
        return Jwts.builder()
                .subject(userId)
                .issuedAt(now)
                .expiration(exp)
                .signWith(key)
                .compact();
    }

    /**
     * 解析并校验 token。
     *
     * @return userId；token 非法/过期返回 {@code null}
     */
    public String parseUserId(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return claims.getSubject();
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("JWT verification failed: {}", ex.getMessage());
            return null;
        }
    }

    /** token 是否已过期（用于区分 40103 与 40101）。 */
    public boolean isExpired(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            Date exp = claims.getExpiration();
            return exp != null && exp.toInstant().isBefore(java.time.Instant.now());
        } catch (io.jsonwebtoken.ExpiredJwtException ex) {
            return true;
        } catch (JwtException | IllegalArgumentException ex) {
            return false;
        }
    }

    public OffsetDateTime expiryOf(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return OffsetDateTime.ofInstant(claims.getExpiration().toInstant(),
                java.time.ZoneId.systemDefault());
    }
}
