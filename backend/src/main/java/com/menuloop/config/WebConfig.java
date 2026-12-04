package com.menuloop.config;

import com.menuloop.security.AuthInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * Web 配置：认证拦截器注册 + CORS 策略。
 *
 * <p><b>关于 CORS：</b><br>
 * 本项目采用「单 JAR」部署——Vue 产物打包进 Spring Boot 静态资源，
 * 前端与接口同源，因此<b>生产环境不需要 CORS</b>。
 *
 * <p>仅在本地开发时需要：Vite dev server 跑在 5173，接口在 8088，
 * 通过 vite.config.js 的 proxy 转发即可，也<b>不需要</b>后端开 CORS。
 *
 * <p>因此此处只保留一个空配置占位，避免误加宽泛的 {@code allowedOrigins("*")}
 * 造成安全隐患。若将来改为前后端分离部署，再在此显式配置白名单域名。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    /**
     * 免认证白名单（契约 {@code 02} §0：register / login / health 除外）。
     *
     * <p>刻意用<b>精确路径</b>而非通配，避免 {@code /api/auth/**} 把
     * {@code /api/auth/me} 也放行 —— 那会让「未登录也能读资料」成为漏洞。
     * {@code /api/version} 与 H2 控制台无需认证，便于探针与本地调试。
     *
     * <p>{@code /api/demo/credentials} 也在白名单：登录页需要在<b>拿到 token 之前</b>
     * 展示「Try Demo」所需的凭据。演示账号密码是公开固定值，不构成泄漏。
     * 注意 {@code /api/demo/reset} <b>不</b>在白名单中，重置必须登录。
     */
    private static final List<String> WHITELIST = List.of(
            "/api/auth/register",
            "/api/auth/login",
            // 忘记密码（v1.13.0）：未登录场景，三个端点必须放行。
            "/api/auth/password/send-code",
            "/api/auth/password/reset",
            "/api/health",
            "/api/version",
            "/api/demo/credentials",
            "/h2-console"
    );

    private final AuthInterceptor authInterceptor;

    public WebConfig(AuthInterceptor authInterceptor) {
        this.authInterceptor = authInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns(WHITELIST);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // 同源部署，默认不需要跨域配置。
        // 如需前后端分离，取消注释并替换为具体域名（切勿使用 "*"）：
        //
        // registry.addMapping("/api/**")
        //         .allowedOrigins("https://your-frontend-domain.example")
        //         .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
        //         .allowedHeaders("*")
        //         .allowCredentials(true);
    }
}
