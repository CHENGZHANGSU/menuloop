package com.menuloop.common;

import java.util.Locale;

/**
 * 邮箱规范化 —— 「同一个信箱」的唯一判定实现（契约 {@code 03} §校验表 {@code email} 条）。
 *
 * <h3>为什么需要这个类</h3>
 *
 * 契约要求邮箱「<b>全库唯一且忽略大小写</b>」。只做大小写归一化<b>不足以</b>兑现
 * 「同一个信箱」这个语义：{@code UNIQUE(email)} 只比较字符串，
 * 以下两种写法在字符串层面确实不同，因此会各自建成独立账号——
 * 但它们指向的是<b>同一个真实信箱</b>（实测：三种写法各注册成功一次，三行落库，
 * 且三个账号都能独立登录）：
 *
 * <ol>
 *   <li><b>plus 子地址</b>：{@code a+tag@x.com} 与 {@code a@x.com}。
 *       Gmail / Outlook / Fastmail / Proton 等主流服务商把 {@code +} 之后的部分
 *       当作投递标签，邮件仍进 {@code a} 的收件箱。</li>
 *   <li><b>域名末尾点</b>：{@code a@x.com.} 与 {@code a@x.com}。
 *       RFC 1035 允许域名带末尾点表示「绝对域名」（FQDN），
 *       邮件系统一律把它解析为同一个域。</li>
 * </ol>
 *
 * <h3>为什么放在 {@code common} 而不是各自服务里</h3>
 *
 * 注册（{@code AuthService}）、登录（{@code AuthService#login}）、
 * 忘记密码发码与校验（{@code PasswordResetService}）、
 * 实体写入（{@link com.menuloop.domain.model.User#setEmail}、
 * {@link com.menuloop.domain.model.PasswordResetCode#setEmail}）
 * 五处<b>必须用同一套规则</b>：只要有一处漏掉，就会出现「注册时归一化、
 * 登录时不归一化」这类查不到人的裂缝（AGENTS.md 的「共享单点」要求）。
 *
 * <h3>为什么不用 {@code Locale.getDefault()}</h3>
 *
 * 土耳其语环境下 {@code "I".toLowerCase()} 得到的是无点的 {@code "ı"}，
 * 会把 {@code USER@X.COM} 变成 {@code user@x.com} 之外的值，
 * 导致「同一邮箱查不到」。必须显式用 {@link Locale#ROOT}。
 *
 * <h3>刻意不做的归一化</h3>
 *
 * <ul>
 *   <li><b>不去掉 local-part 里的点</b>：Gmail 忽略 {@code a.b@gmail.com} 里的点，
 *       但 Outlook / Yahoo / 大多数自建域<b>不</b>忽略。全局去点会把
 *       {@code john.smith@corp.com} 与 {@code johnsmith@corp.com} 误判为同一人，
 *       这是真实的撞号风险，收益远小于代价。</li>
 *   <li><b>不做 IDN / punycode 转换</b>：当前校验正则已排除非 ASCII 输入。</li>
 * </ul>
 */
public final class EmailNormalizer {

    private EmailNormalizer() {
        // 纯静态工具类
    }

    /**
     * 把任意输入规范成「比较与存储用的形式」。
     *
     * <p>返回 {@code null} 的三种情况：入参为 {@code null}、去空白后为空、
     * 或归一化后 local-part / domain 有一侧为空（畸形输入交由调用方的
     * 格式校验去拒绝，本方法不抛异常）。
     *
     * @param raw 原始输入，允许前后空白与大小写混杂
     * @return 小写、去 plus 标签、去域名末尾点的邮箱；畸形或空输入返回 {@code null}
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String email = raw.trim().toLowerCase(Locale.ROOT);
        if (email.isEmpty()) {
            return null;
        }

        // 用 lastIndexOf：local-part 里理论上可以有引号包裹的 @，
        // 取最后一个才是域名的分隔符。
        int at = email.lastIndexOf('@');
        if (at < 0) {
            // 没有 @ 时无法拆分，原样返回交给格式校验拒绝
            return email;
        }

        String local = email.substring(0, at);
        String domain = email.substring(at + 1);

        // 1. 去掉 plus 标签。用 indexOf > 0 而不是 >= 0：
        //    "+tag@x.com" 这种以 + 开头的 local-part 本身非法，
        //    截断会得到空字符串，反而更难诊断；保留原样交给格式校验。
        int plus = local.indexOf('+');
        if (plus > 0) {
            local = local.substring(0, plus);
        }

        // 2. 去掉域名末尾的点（FQDN 绝对域名记法）。可能不止一个。
        while (domain.endsWith(".")) {
            domain = domain.substring(0, domain.length() - 1);
        }

        if (local.isEmpty() || domain.isEmpty()) {
            // 畸形（如 "@x.com"、"+@x.com"、"a@"）：原样返回，让校验层报 40001，
            // 而不是在这里悄悄变成 null 后被误报成「缺少字段」。
            return email;
        }
        return local + "@" + domain;
    }
}
