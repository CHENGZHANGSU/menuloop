package com.menuloop.security;

import com.menuloop.common.ApiException;
import com.menuloop.common.ErrorCode;

import java.util.function.Function;

/**
 * 当前登录主体解析器（横切强制点）。
 *
 * <p><b>为什么用 ThreadLocal 而不是方法参数</b>：
 * 每个 Controller 都手写 {@code @RequestAttribute CurrentUser} 容易被漏写，
 * 漏写就意味着某个接口忘了做家庭隔离。这里把「取 familyId」收成一个必失败的方法，
 * 让漏写变成<b>编译期/运行期立刻暴露的错误</b>，而不是静默的安全漏洞。
 *
 * <p>由 {@link AuthInterceptor} 在请求开始时 {@link #set}，请求结束时 {@link #clear}。
 */
public final class CurrentUserContext {

    private static final ThreadLocal<CurrentUser> HOLDER = new ThreadLocal<>();

    private CurrentUserContext() {
    }

    static void set(CurrentUser user) {
        HOLDER.set(user);
    }

    static void clear() {
        HOLDER.remove();
    }

    /**
     * 取当前登录主体，未认证则抛 {@code 40101}。
     *
     * <p>理论上被拦截器放行的接口才会有值；这里再判一次是为了防止
     * 将来有人把某路径加进白名单却忘了鉴权。
     */
    public static CurrentUser require() {
        CurrentUser user = HOLDER.get();
        if (user == null) {
            throw new ApiException(ErrorCode.AUTHENTICATION_REQUIRED);
        }
        return user;
    }

    /**
     * 取当前家庭 ID，没有家庭则抛 {@code 40301}。
     *
     * <p>所有业务查询/写入必须以此作为强制过滤条件（A05 / I09）。
     */
    public static String requireFamilyId() {
        CurrentUser user = require();
        if (!user.hasFamily()) {
            // 未加入家庭不属于「跨家庭访问」，但它同样意味着无权访问家庭数据。
            // 契约未单列该错误码，复用 40301 最贴近语义且不泄漏额外信息。
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        return user.familyId();
    }

    /**
     * 家庭管理员强制校验（A05 权限矩阵）。
     *
     * <p>契约 v1.1：非管理员一律 {@code 40302}（<b>不是 40920</b>）。
     */
    public static CurrentUser requireAdmin() {
        CurrentUser user = require();
        if (!user.isAdmin()) {
            throw new ApiException(ErrorCode.ADMIN_ONLY);
        }
        return user;
    }

    /** 便捷方法：取当前用户 ID。 */
    public static String requireUserId() {
        return require().userId();
    }

    /**
     * 安全包装：对资源做归属校验。
     *
     * <p>统一返回 {@code 40301} 而不是 404，避免用响应差异枚举他人数据（契约 03）。
     */
    public static <T> T checkOwnership(T resource, Function<T, String> familyIdExtractor) {
        if (resource == null || !requireFamilyId().equals(familyIdExtractor.apply(resource))) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        return resource;
    }
}
