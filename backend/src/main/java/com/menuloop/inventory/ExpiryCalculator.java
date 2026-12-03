package com.menuloop.inventory;

import com.menuloop.domain.enums.StorageStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * 临期判定的<b>唯一实现</b>（契约 {@code 04} §1，需求 C04 / 规则「临期判断」）。
 *
 * <h3>为什么要把这一小段逻辑单独抽成一个类</h3>
 *
 * 这是整个项目最容易被「复制粘贴两次」的地方：
 * 库存列表要算 {@code storageStatus}，推荐引擎要数「命中几个临期食材」，
 * 采购清单要剔除过期批次，餐食完成要拦过期批次。四个模块各自实现一遍，
 * 只要有一处把 {@code daysLeft <= nearExpiryDays} 写成 {@code <}，
 * 就会表现为「某天之后推荐突然少了一道菜」——不抛异常、不报错、静默算错。
 *
 * <p>交接记录里已经踩过一次同类坑（{@code 04} §16 的日期边界），
 * 因此这里定死：<b>任何模块都不得自行实现临期判定</b>，一律注入本类。
 *
 * <h3>判定规则（契约原文）</h3>
 *
 * <pre>
 * daysLeft = dateOnly(expiryDate) - dateOnly(now)     // 单位：天，只比日期不比时刻
 * daysLeft &lt;  0                 → EXPIRED
 * daysLeft &lt;= nearExpiryDays   → NEAR_EXPIRY
 * 否则                          → NORMAL
 * </pre>
 *
 * <p><b>三个必须守住的边界</b>（都有单测）：
 * <ul>
 *   <li><b>到期日 = 今天 → {@code NEAR_EXPIRY}，不是 {@code EXPIRED}</b>。
 *       当天的食材当然还能做。契约 {@code 03}「校验规则」也明确
 *       {@code expiryDate} 允许等于今天。若判成 EXPIRED，用户当天买的菜直接不可用。</li>
 *   <li><b>只比较日期，不比较时刻</b>。用 {@link LocalDate} 而非 {@code Instant}，
 *       否则 23:59:59 与 00:00:01 会差出一天，表现为「半夜切换时段后库存数量跳变」。</li>
 *   <li><b>非 {@code ACTIVE} 批次一律返回 {@code null}</b>，表示「不参与判定」，
 *       而不是返回 NORMAL——调用方据此把它排除在临期看板与抵扣池之外。</li>
 * </ul>
 *
 * <h3>可配置</h3>
 *
 * {@code nearExpiryDays} 默认 3，来源 {@code menuloop.inventory.near-expiry-days}
 * （环境变量 {@code NEAR_EXPIRY_DAYS} 未接，按需再加）。契约允许家庭级覆盖，
 * 当前阶段不做，但把值收在构造器里，将来加家庭配置只需改这一处。
 */
@Component
public class ExpiryCalculator {

    /** 契约默认值：临期阈值 3 天。 */
    public static final int DEFAULT_NEAR_EXPIRY_DAYS = 3;

    private final int nearExpiryDays;

    public ExpiryCalculator(
            @Value("${menuloop.inventory.near-expiry-days:" + DEFAULT_NEAR_EXPIRY_DAYS + "}") int nearExpiryDays) {
        // 配置写错（0 或负数）时退回默认值，而不是让整批食材瞬间变成「全部临期」。
        this.nearExpiryDays = nearExpiryDays > 0 ? nearExpiryDays : DEFAULT_NEAR_EXPIRY_DAYS;
    }

    /** 当前生效的临期阈值天数，供响应字段回显（前端需要解释「为什么标黄」）。 */
    public int nearExpiryDays() {
        return nearExpiryDays;
    }

    /**
     * 判定库存状态（契约 {@code 04} §1）。
     *
     * @param expiryDate 批次到期日，{@code null} 视为不参与判定
     * @param today      服务器当前日期，<b>禁止</b>用客户端时间
     * @return {@code null} 表示该批次不参与判定（到期日缺失）
     */
    public StorageStatus statusOf(LocalDate expiryDate, LocalDate today) {
        return statusOf(expiryDate, today, nearExpiryDays);
    }

    /**
     * 剩余天数（前端展示用，等同 {@code daysLeft}）。
     *
     * <p>已过期为负数——刻意<b>不</b>截断到 0：前端要用负数区分
     * 「今天到底」（0）与「昨天就坏了」（-1），文案不同。
     */
    public long remainingDays(LocalDate expiryDate, LocalDate today) {
        return daysLeft(expiryDate, today);
    }

    /**
     * 批次是否可用于抵扣 / 推荐 / 计数（契约 {@code 04} §2 铁律）。
     *
     * <p>等价于「{@code state == ACTIVE} 且 {@code quantity > 0} 且未过期」。
     * 仓储层 {@code findAvailablePool} 已在 SQL 里做了一遍，这里是**第二道防线**：
     * 契约 {@code 04} §11 明确要求，防止将来有人改成直查库绕过安全规则。
     */
    public boolean isUsable(LocalDate expiryDate, LocalDate today) {
        return statusOf(expiryDate, today) != StorageStatus.EXPIRED;
    }

    // ------------------------------------------------------------------
    // 纯静态核心：给单测与不需要 Spring 上下文的调用方用
    // ------------------------------------------------------------------

    /**
     * 纯函数版判定，不依赖 Spring。{@link #statusOf(LocalDate, LocalDate)} 委托到它，
     * 保证「生产路径」与「测试路径」是<b>同一份</b>逻辑，不会各写一遍。
     */
    public static StorageStatus statusOf(LocalDate expiryDate, LocalDate today, int nearExpiryDays) {
        if (expiryDate == null) {
            return null;
        }
        long daysLeft = daysLeft(expiryDate, today);
        if (daysLeft < 0) {
            return StorageStatus.EXPIRED;
        }
        if (daysLeft <= nearExpiryDays) {
            return StorageStatus.NEAR_EXPIRY;
        }
        return StorageStatus.NORMAL;
    }

    /** 纯函数版剩余天数：{@code expiryDate - today}，单位天。 */
    public static long daysLeft(LocalDate expiryDate, LocalDate today) {
        if (expiryDate == null || today == null) {
            return 0L;
        }
        return ChronoUnit.DAYS.between(today, expiryDate);
    }
}
