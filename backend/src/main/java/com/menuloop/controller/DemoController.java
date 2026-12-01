package com.menuloop.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.menuloop.common.ApiResponse;
import com.menuloop.dto.DemoResetResult;
import com.menuloop.security.CurrentUserContext;
import com.menuloop.service.DemoService;
import com.menuloop.service.IdempotencyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 演示数据接口（需求 A07）。
 *
 * <p>{@code POST /api/demo/reset} 让评委反复体验，不必担心把演示数据弄乱。
 * <b>只影响 {@code isDemo=true} 的家庭</b>，真实账号数据不受影响。
 */
@RestController
@RequestMapping("/api/demo")
public class DemoController {

    private static final Logger log = LoggerFactory.getLogger(DemoController.class);

    private static final TypeReference<DemoResetResult> RESET_TYPE =
            new TypeReference<DemoResetResult>() {
            };

    private final DemoService demoService;
    private final IdempotencyService idempotencyService;

    public DemoController(DemoService demoService, IdempotencyService idempotencyService) {
        this.demoService = demoService;
        this.idempotencyService = idempotencyService;
    }

    /**
     * 重置演示家庭数据（契约 {@code 02} §A → {@code {ok: true}}）。
     *
     * <p>需要登录（不在白名单内）：避免任意人反复触发重建造成资源浪费。
     * 但<b>不限制必须是演示家庭管理员</b> —— 评委可能用自己注册的账号来点这个按钮，
     * 该操作的副作用仅限于演示家庭，不会触碰调用者的数据。
     *
     * <p><b>幂等</b>：接入 {@link IdempotencyService}（契约 v1.3 要求
     * {@code DEMO_RESET} 属需幂等操作）。重复点击/网络重试只重建一次。
     * 注意幂等键以<b>调用者所属家庭</b>为隔离维度，与演示家庭本身无关。
     */
    @PostMapping("/reset")
    public ApiResponse<DemoResetResult> reset(
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {

        // 触发一次登录态校验：未登录会在这里抛 40101，避免匿名刷接口
        String callerId = CurrentUserContext.requireUserId();
        String callerFamilyId = CurrentUserContext.requireFamilyId();

        DemoResetResult result = idempotencyService.execute(
                callerFamilyId,
                IdempotencyService.OP_DEMO_RESET,
                idemKey,
                RESET_TYPE,
                () -> {
                    demoService.reset();
                    log.info("[Demo] reset 由用户 {} 触发，已重建演示数据", callerId);
                    return new DemoResetResult(true);
                });

        return ApiResponse.ok(result);
    }

    /**
     * 演示账号信息（便于前端登录页展示「Try Demo」按钮所需的凭据）。
     *
     * <p>这是<b>公开</b>信息：演示账号的密码本来就是写在文档里的固定值，
     * 展示它不构成泄漏；真实账号的凭据永不通过任何接口暴露。
     */
    @GetMapping("/credentials")
    public ApiResponse<Map<String, Object>> credentials() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("username", DemoService.DEMO_USERNAME);
        data.put("password", DemoService.DEMO_PASSWORD);
        data.put("email", DemoService.DEMO_EMAIL);
        data.put("familyName", DemoService.DEMO_FAMILY_NAME);
        data.put("inviteCode", DemoService.DEMO_INVITE_CODE);
        return ApiResponse.ok(data);
    }
}
