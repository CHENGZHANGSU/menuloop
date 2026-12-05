package com.menuloop.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link EmailNormalizer} 的归一化断言（契约 {@code 03} §校验表 {@code email}：
 * 「全库唯一且忽略大小写」）。
 *
 * <h3>这些断言防的是什么</h3>
 *
 * 修复前实测：同一信箱的三种写法各自注册成功、落三行、三个账号都能独立登录，
 * 因为 {@code UNIQUE(email)} 只做字符串比较。这组测试把「三种写法必须折叠成一个值」
 * 钉死在单元层，不依赖数据库。
 *
 * <p>刻意用<b>可读的字面量</b>而不是随机邮箱：归一化的正确性在于「哪些写法等价」，
 * 随机值测不出等价类。
 */
class EmailNormalizerTest {

    @Nested
    @DisplayName("折叠：同一个真实信箱的不同写法")
    class Collapses {

        @Test
        @DisplayName("plus 子地址折叠到主地址（Gmail/Outlook 语义）")
        void plusSubAddress() {
            assertThat(EmailNormalizer.normalize("a+tag@x.com"))
                    .as("+tag 是投递标签，邮件仍进 a 的收件箱")
                    .isEqualTo("a@x.com");
            assertThat(EmailNormalizer.normalize("a+newsletter+weekly@x.com"))
                    .as("多个 + 也只保留第一个之前的部分")
                    .isEqualTo("a@x.com");
        }

        @Test
        @DisplayName("域名末尾点折叠（RFC 1035 FQDN 绝对域名记法）")
        void trailingDot() {
            assertThat(EmailNormalizer.normalize("a@x.com.")).isEqualTo("a@x.com");
            assertThat(EmailNormalizer.normalize("a@x.com....")).isEqualTo("a@x.com");
        }

        @Test
        @DisplayName("大小写折叠")
        void caseFolding() {
            assertThat(EmailNormalizer.normalize("A@X.COM")).isEqualTo("a@x.com");
            assertThat(EmailNormalizer.normalize("MiXeD@CaSe.CoM")).isEqualTo("mixed@case.com");
        }

        @Test
        @DisplayName("前后空白剪裁")
        void trimsWhitespace() {
            assertThat(EmailNormalizer.normalize("  a@x.com  ")).isEqualTo("a@x.com");
            assertThat(EmailNormalizer.normalize("\ta@x.com\n")).isEqualTo("a@x.com");
        }

        @Test
        @DisplayName("三种写法叠加后仍收敛为同一个值")
        void allCombinationsConverge() {
            String canonical = "a@x.com";
            assertThat(EmailNormalizer.normalize(" A+tag@X.COM.  "))
                    .as("大小写 + plus 标签 + 末尾点 + 空白，一次全部折掉")
                    .isEqualTo(canonical);
        }

        @Test
        @DisplayName("土耳其语环境下的 I 不会产生无点 ı（必须用 Locale.ROOT）")
        void turkishLocaleSafety() {
            // 若实现用了 Locale.getDefault()，土耳其语环境下 "I".toLowerCase() 得到 "ı"，
            // 这里会变成 "user@x.com" 之外的值。断言与运行环境的默认 locale 无关。
            assertThat(EmailNormalizer.normalize("USER@X.COM")).isEqualTo("user@x.com");
            assertThat(EmailNormalizer.normalize("III@X.COM")).isEqualTo("iii@x.com");
        }
    }

    @Nested
    @DisplayName("不折叠：故意保留的差异（避免误伤真实用户）")
    class Preserves {

        @Test
        @DisplayName("local-part 内部的点保留")
        void keepsDotsInLocalPart() {
            // Gmail 忽略 a.b 里的点，但 Outlook/Yahoo/自建域不忽略。
            // 全局去点会把 john.smith@corp.com 与 johnsmith@corp.com 误判为同一人。
            assertThat(EmailNormalizer.normalize("john.smith@corp.com"))
                    .isNotEqualTo(EmailNormalizer.normalize("johnsmith@corp.com"))
                    .isEqualTo("john.smith@corp.com");
        }

        @Test
        @DisplayName("同 local-part、不同域名不折叠")
        void differentDomainsStayDistinct() {
            assertThat(EmailNormalizer.normalize("a@x.com"))
                    .isNotEqualTo(EmailNormalizer.normalize("a@y.com"));
        }

        @Test
        @DisplayName("两个不同用户的真实地址前缀不同，不会被误折叠")
        void distinctUsersStayDistinct() {
            assertThat(EmailNormalizer.normalize("alice@x.com"))
                    .isNotEqualTo(EmailNormalizer.normalize("bob@x.com"));
        }
    }

    @Nested
    @DisplayName("空值与畸形输入的边界")
    class EdgeCases {

        @Test
        @DisplayName("null 与纯空白 → null")
        void nullAndBlank() {
            assertThat(EmailNormalizer.normalize(null)).isNull();
            assertThat(EmailNormalizer.normalize("")).isNull();
            assertThat(EmailNormalizer.normalize("   ")).isNull();
            assertThat(EmailNormalizer.normalize("\t\n")).isNull();
        }

        @Test
        @DisplayName("没有 @ 的输入原样返回（交给格式校验报 40001）")
        void noAtSign() {
            assertThat(EmailNormalizer.normalize("notanemail")).isEqualTo("notanemail");
        }

        @Test
        @DisplayName("以 + 开头的 local-part 不截断成空串")
        void leadingPlusNotTruncated() {
            // "+tag@x.com" 本身非法；若用 indexOf >= 0 截断会得到 "@x.com" 甚至空 local，
            // 更难诊断。这里保留原样，让 EMAIL_PATTERN / 业务校验去拒绝。
            assertThat(EmailNormalizer.normalize("+tag@x.com")).isEqualTo("+tag@x.com");
        }

        @Test
        @DisplayName("空 local-part 或空域名不抛异常，原样返回")
        void emptyPartsDoNotThrow() {
            assertThat(EmailNormalizer.normalize("@x.com")).isEqualTo("@x.com");
            assertThat(EmailNormalizer.normalize("a@")).isEqualTo("a@");
            // "a@." → 域名折成空，仍原样返回而不是 NPE
            assertThat(EmailNormalizer.normalize("a@.")).isEqualTo("a@.");
        }

        @Test
        @DisplayName("幂等：归一化两次与一次结果相同")
        void idempotent() {
            String[] inputs = {
                    " A+tag@X.COM. ", "a@x.com", "john.smith@corp.com",
                    "MiXeD@CaSe.CoM", "user@x.com"
            };
            for (String input : inputs) {
                String once = EmailNormalizer.normalize(input);
                assertThat(EmailNormalizer.normalize(once))
                        .as("幂等性对 %s 必须成立（重复归一化不得继续变形）", input)
                        .isEqualTo(once);
            }
        }
    }
}
