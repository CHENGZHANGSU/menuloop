package com.menuloop.dto.request;

/**
 * 登录请求（契约 {@code 02} §A）。
 *
 * <h3>v1.5.0：支持用邮箱登录</h3>
 *
 * 原型 `前端设计/MenuLoop.html` 第 1 屏（Sign in）的账号字段标签是
 * <b>Email address</b>，占位符 {@code you@example.com}；
 * 第 2 屏（Create an account）同样用 Email，并多一个 Confirm password。
 * 用户已裁定「按原型用 Email，我来改后端」，故本 DTO 增加 {@code email}。
 *
 * <h3>三种入参形态都要接受（向后兼容）</h3>
 *
 * <table border="1">
 *   <tr><th>请求体</th><th>行为</th></tr>
 *   <tr><td>{@code {"username":"demo","password":"..."}}</td><td>按用户名登录（原有行为，不受影响）</td></tr>
 *   <tr><td>{@code {"email":"a@b.com","password":"..."}}</td><td>按邮箱登录（新增）</td></tr>
 *   <tr><td>两者都给</td><td>{@code email} 优先——前端只填一个字段，同时给属于调用方异常，取其显式意图</td></tr>
 * </table>
 *
 * <p><b>为什么保留 {@code username} 而不是直接改名</b>：
 * {@code verify-login.ps1} 与 `.buildcheck/verify-runtime.mjs` 都在用
 * {@code {"username":"demo",...}} 断言登录链路，改名会让它们全红。
 * 加字段是纯增量，两者都能跑。
 *
 * <p><b>安全</b>：无论按哪种方式找不到人，一律返回 {@code 40102}（不区分账号是否存在），
 * 避免枚举探测（契约 {@code 03}）。
 */
public record LoginRequest(String username, String email, String password) {

    /** 向后兼容的构造器：仅用户名登录（原有调用方，含 {@code demoLogin}）。 */
    public LoginRequest(String username, String password) {
        this(username, null, password);
    }

    /**
     * 本次登录实际使用的账号标识。
     *
     * <p>{@code email} 优先，两者都没有时返回 {@code null}，
     * 由 Service 判定为「缺少字段」（{@code 40002}）。
     */
    public String account() {
        if (email != null && !email.isBlank()) {
            return email.trim();
        }
        return username;
    }

    /** 本次登录是否走邮箱通道——决定 Service 用哪个仓储方法查人。 */
    public boolean viaEmail() {
        return email != null && !email.isBlank();
    }
}
