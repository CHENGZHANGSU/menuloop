package com.menuloop.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web 配置。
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
