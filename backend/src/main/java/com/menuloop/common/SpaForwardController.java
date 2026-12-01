package com.menuloop.common;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * SPA 路由回退控制器。
 *
 * <p>Vue Router 使用 history 模式，前端路由（如 /menu/recommend）在服务端并不存在。
 * 用户直接访问或在子页刷新时，Spring 会返回 404。本控制器把「非 API、非静态资源」
 * 的未知路径统一转发到 index.html，交由 Vue Router 处理。
 *
 * <p>关键排除项（缺一不可）：
 * <ul>
 *   <li>{@code api}        —— 接口 404 必须返回 JSON，不能被转成 HTML</li>
 *   <li>{@code h2-console} —— 本地数据库控制台</li>
 *   <li>{@code error}      —— Spring 默认错误页</li>
 *   <li>{@code assets}     —— Vite 打包产物目录</li>
 * </ul>
 *
 * <p>带点号的路径（favicon.ico、main.js 等）由 {@code [^\.]*} 排除，
 * 避免静态资源请求被误转发。
 */
@Controller
public class SpaForwardController {

    @GetMapping(value = {
            "/",
            "/{path:^(?!api|h2-console|error|assets)[^\\.]*}",
            "/{path:^(?!api|h2-console|error|assets)[^\\.]*}/**"
    })
    public String forward() {
        return "forward:/index.html";
    }
}
