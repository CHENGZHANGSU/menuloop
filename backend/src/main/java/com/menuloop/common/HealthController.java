package com.menuloop.common;

import com.menuloop.config.StartupReadiness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * 健康检查与版本接口。
 *
 * <p>用途：
 * <ul>
 *   <li>云平台健康探针（Railway / Render / Koyeb 的 healthcheckPath）</li>
 *   <li>确认 Neon 连接是否存活（含 scale-to-zero 唤醒后）</li>
 *   <li>本地 {@code verify-login.ps1} 判定后端是否可开始测试</li>
 * </ul>
 *
 * <h3>两种状态</h3>
 *
 * <table border="1">
 *   <caption>响应语义</caption>
 *   <tr><th>阶段</th><th>HTTP</th><th>响应</th></tr>
 *   <tr><td>启动中（种子器未跑完）</td><td>503</td><td>{@code {"status":"starting"}}</td></tr>
 *   <tr><td>已就绪</td><td>200</td><td>{@code {"status":"ok"}}</td></tr>
 * </table>
 *
 * <p><b>为什么启动期要返回 503 而不是直接 200：</b>
 * Tomcat 先于 {@code CommandLineRunner} 启动，中间约 0.9 秒的窗口里演示账号尚不存在，
 * 此时登录会得到 40102。返回 200 会让探针与验证脚本误判「可以测了」，
 * 造成「偶发大面积失败」的假象。详见 {@link StartupReadiness}。
 *
 * <p><b>仍然不查数据库：</b>数据库挂起时不应被平台误判为不健康而重启容器，
 * 所以本接口只反映「启动初始化是否完成」，不反映 Neon 存活。
 */
@RestController
public class HealthController {

    private final StartupReadiness readiness;

    public HealthController(StartupReadiness readiness) {
        this.readiness = readiness;
    }

    @GetMapping("/api/health")
    public ResponseEntity<ApiResponse<HealthStatus>> health() {
        String now = OffsetDateTime.now().toString();
        if (!readiness.isReady()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.ok(new HealthStatus("starting", now)));
        }
        return ResponseEntity.ok(ApiResponse.ok(new HealthStatus("ok", now)));
    }

    public record HealthStatus(String status, String time) {
    }
}
