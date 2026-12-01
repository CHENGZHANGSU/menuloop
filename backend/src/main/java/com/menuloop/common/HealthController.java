package com.menuloop.common;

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
 * </ul>
 *
 * <p>注意：本接口不查数据库，只反映进程状态，
 * 避免数据库挂起时被平台误判为不健康而重启容器。
 */
@RestController
public class HealthController {

    @GetMapping("/api/health")
    public ApiResponse<HealthStatus> health() {
        return ApiResponse.ok(new HealthStatus("ok", OffsetDateTime.now().toString()));
    }

    public record HealthStatus(String status, String time) {
    }
}
