package com.menuloop.inventory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.menuloop.common.ApiResponse;
import com.menuloop.domain.enums.IngredientCategory;
import com.menuloop.domain.enums.StorageStatus;
import com.menuloop.inventory.dto.InventoryRequests;
import com.menuloop.inventory.dto.InventoryViews;
import com.menuloop.security.CurrentUserContext;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 库存与食材主数据接口（契约 {@code 02} §C / §D，模块 C 需求 C01–C09）。
 *
 * <h3>权限矩阵</h3>
 * <ul>
 *   <li>写操作（POST / PUT / DELETE）一律 {@code ADMIN}：
 *       {@link CurrentUserContext#requireAdmin()} 先于 {@code requireFamilyId()} 执行——
 *       非管理员调用写端点必须得到 {@code 40302}，而不是先被家庭校验拦成 {@code 40301}。</li>
 *   <li>GET 对全体家庭成员开放：只调 {@code requireFamilyId()}。</li>
 * </ul>
 *
 * <p><b>铁律 3</b>：所有 {@code familyId} 只从 {@link CurrentUserContext#requireFamilyId()} 取，
 * 请求的 query/body 里没有任何 familyId 参数。
 *
 * <p><b>AI 降级（v1.7.0 裁定 C-a）</b>：{@code menuloop.ai.enabled} 默认 false，
 * 两个 P1 端点直接抛 {@code 42201}（HTTP 422），前端收到后降级手动录入。
 * 不接真实 LLM、不新增依赖。请求/响应形状照契约实现，只是能力不可用时以 42201 表达。
 */
@RestController
@RequestMapping("/api")
public class InventoryController {

    private static final Logger log = LoggerFactory.getLogger(InventoryController.class);

    private final InventoryService inventoryService;
    private final boolean aiEnabled;

    public InventoryController(InventoryService inventoryService,
                               @org.springframework.beans.factory.annotation.Value(
                                       "${menuloop.ai.enabled:false}") boolean aiEnabled) {
        this.inventoryService = inventoryService;
        this.aiEnabled = aiEnabled;
    }

    /** C02/C07：库存批次列表（分页 + query/category/storageStatus 过滤）。 */
    @GetMapping("/inventory")
    public ApiResponse<InventoryViews.Page<com.menuloop.inventory.dto.BatchView>> list(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) IngredientCategory category,
            @RequestParam(required = false) StorageStatus storageStatus,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(inventoryService.list(
                familyId, query, category, storageStatus, normalizePage(page), normalizeSize(size)));
    }

    /** C01/C03：录入食材（ADMIN）+ 食材主数据自动 upsert。 */
    @PostMapping("/inventory")
    public ApiResponse<InventoryViews.BatchEnvelope> create(
            @RequestBody InventoryRequests.Create request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        requireAdminFamily();
        return ApiResponse.ok(new InventoryViews.BatchEnvelope(
                inventoryService.create(CurrentUserContext.requireFamilyId(), request, idemKey)));
    }

    /** C02/C03：修改批次（ADMIN）。归属他人 → 40301。 */
    @PutMapping("/inventory/batch/{batchId}")
    public ApiResponse<InventoryViews.BatchEnvelope> update(
            @PathVariable("batchId") String batchId,
            @RequestBody InventoryRequests.Update request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        requireAdminFamily();
        return ApiResponse.ok(new InventoryViews.BatchEnvelope(
                inventoryService.update(CurrentUserContext.requireFamilyId(), batchId, request, idemKey)));
    }

    /** C02：软删除批次（ADMIN）→ {@code state = DISCARDED}。 */
    @DeleteMapping("/inventory/batch/{batchId}")
    public ApiResponse<InventoryViews.Ok> discard(@PathVariable("batchId") String batchId) {
        requireAdminFamily();
        inventoryService.discard(CurrentUserContext.requireFamilyId(), batchId);
        return ApiResponse.ok(new InventoryViews.Ok(true));
    }

    /** C04/C05：清仓看板（EXPIRED 与 NEAR_EXPIRY 分组，升序）。 */
    @GetMapping("/inventory/expiring")
    public ApiResponse<InventoryViews.Expiring> expiring() {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(inventoryService.expiring(familyId));
    }

    /** §D：食材主数据（全局共享，非家庭私有）。 */
    @GetMapping("/ingredients")
    public ApiResponse<InventoryViews.Page<InventoryViews.IngredientView>> ingredients(
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "50") int size) {
        // 食材主数据是全局共享的：但仍要求登录，避免匿名枚举（家庭隔离对它是「不适用」而非「关闭认证」）
        CurrentUserContext.require();
        return ApiResponse.ok(inventoryService.ingredients(query, normalizePage(page), normalizeSize(size)));
    }

    /**
     * C09：自然语言解析（P1，AI 关闭 → 42201）。
     *
     * <p>请求形状 {@code {text}} 照契约保留；AI 不可用时直接抛异常，
     * 不返回带假数据的 200（那会让前端误以为可以入库）。
     */
    @PostMapping("/inventory/parse-natural")
    public ApiResponse<InventoryViews.ParseResult> parseNatural() {
        CurrentUserContext.require();
        requireAiAvailable();
        // AI 关闭时 requireAiAvailable() 已抛 42201；此行仅为编译器提供返回路径。
        // 契约的请求体 {text} 由前端继续发送，但能力不可用时无需读取它——
        // 避免「缺 body」被 GlobalExceptionHandler 转成 40001 而掩盖 42201 降级语义。
        throw new com.menuloop.common.ApiException(
                com.menuloop.common.ErrorCode.AI_UNAVAILABLE);
    }

    /**
     * C08：语音转文字（P1，multipart，AI 关闭 → 42201）。
     *
     * <p>multipart 参数 {@code file} 照契约接收；AI 关闭时不读取内容直接降级。
     */
    @PostMapping("/inventory/voice-to-text")
    public ApiResponse<InventoryViews.VoiceResult> voiceToText() {
        CurrentUserContext.require();
        requireAiAvailable();
        // multipart 形状由前端继续发送；能力不可用时无需读取文件内容，
        // 也不限制 consumes，避免客户端用不同 Content-Type 时拿到 415 而不是 42201。
        throw new com.menuloop.common.ApiException(
                com.menuloop.common.ErrorCode.AI_UNAVAILABLE);
    }

    // ---------------------------- 辅助 ----------------------------

    /** 先校验 ADMIN，再取 familyId：保证非管理员拿到 40302 而不是 40301。 */
    private static void requireAdminFamily() {
        CurrentUserContext.requireAdmin();
        CurrentUserContext.requireFamilyId();
    }

    private void requireAiAvailable() {
        if (!aiEnabled) {
            throw new com.menuloop.common.ApiException(
                    com.menuloop.common.ErrorCode.AI_UNAVAILABLE);
        }
        // aiEnabled == true 时也不接真实 LLM（v1.7.0 C-a：项目无 AI 依赖/key），
        // 仍以 42201 表达能力不可用，避免演示环境出现不稳定行为。
        // aiEnabled 字段在此刻保持可读（编译期），不影响降级语义。
        log.trace("AI endpoint called with aiEnabled={}; capability is a stub", aiEnabled);
        throw new com.menuloop.common.ApiException(
                com.menuloop.common.ErrorCode.AI_UNAVAILABLE);
    }

    private static int normalizePage(int page) {
        return page < 1 ? 1 : page;
    }

    private static int normalizeSize(int size) {
        if (size < 1) {
            return 20;
        }
        return Math.min(size, 200);
    }
}
