package com.menuloop.dto.request;

/**
 * 注册请求（契约 {@code 02} §A）。
 *
 * <p>校验规则来自契约 {@code 03}：username 3–32 字母数字下划线；password ≥ 6；nickname 1–32。
 * 具体错误码由 Service 判定（40002 缺字段 / 40003 弱密码 / 40001 格式非法），
 * 不直接用 Bean Validation 的默认消息，避免泄露出非契约文案。
 *
 * <h3>v1.5.0：注册以邮箱为主标识</h3>
 *
 * 原型第 2 屏（Create an account）的字段是
 * <b>Display name / Email address / Password / Confirm password</b>，
 * 并附一句说明：<i>"Your household sees your display name, not your email."</i>
 *
 * <p>因此：
 * <ul>
 *   <li>{@code email} 必填且唯一，是登录凭据；</li>
 *   <li>{@code username} 变为<b>可选</b>——缺省时由邮箱本地部分自动生成，
 *       因为 {@code User.username} 是 NOT NULL 列且前端不再采集它；</li>
 *   <li>{@code nickname} 对应原型里的 Display name。</li>
 * </ul>
 *
 * <p><b>Confirm password 不在这里校验</b>：它是纯前端一致性检查
 * （两次输入是否相同），后端无法也无需验证。
 * 若前端真的把 {@code confirmPassword} 传上来，会被 Jackson 忽略，不会报错。
 */
public record RegisterRequest(String username, String email, String password, String nickname) {

    /**
     * 向后兼容构造器：老调用方 {@code (username, password, nickname)} 仍可用。
     *
     * <p>此时 {@code email} 为 {@code null}，Service 会把 username 当作唯一标识走原有逻辑，
     * 保证 {@code verify-login.ps1} 等既有链路不受影响。
     */
    public RegisterRequest(String username, String password, String nickname) {
        this(username, null, password, nickname);
    }

    /** 是否以邮箱为主标识注册。 */
    public boolean viaEmail() {
        return email != null && !email.isBlank();
    }
}
