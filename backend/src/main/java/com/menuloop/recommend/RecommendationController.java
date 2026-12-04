package com.menuloop.recommend;

import com.menuloop.common.ApiException;
import com.menuloop.common.ApiResponse;
import com.menuloop.common.ErrorCode;
import com.menuloop.recommend.dto.RecommendationRequests;
import com.menuloop.security.CurrentUserContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

/**
 * 推荐接口（契约 {@code 02} §D，需求 D02–D07）。
 *
 * <p><b>铁律 3</b>：familyId 只从 {@link CurrentUserContext#requireFamilyId()} 取；
 * 只要求登录 + 已加入家庭（推荐是家庭成员通用能力，非 ADMIN 专属）。
 */
@RestController
@RequestMapping("/api")
public class RecommendationController {

    private static final Logger log = LoggerFactory.getLogger(RecommendationController.class);

    private final RecommendationEngine engine;
    private final boolean aiEnabled;

    public RecommendationController(RecommendationEngine engine,
                                    @Value("${menuloop.ai.enabled:false}") boolean aiEnabled) {
        this.engine = engine;
        this.aiEnabled = aiEnabled;
    }

    /** D02–D06：生成候选。 */
    @PostMapping("/recommendations/generate")
    public ApiResponse<RecommendationEngine.GenerationResult> generate(
            @RequestBody(required = false) RecommendationRequests.Generate request) {
        String familyId = CurrentUserContext.requireFamilyId();
        if (request == null || request.memberIds() == null || request.memberIds().isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS);
        }
        LocalDate today = LocalDate.now();
        RecommendationEngine.GenerationResult result = engine.generate(
                familyId, request.targetDate(), request.mealType(),
                request.memberIds(), request.scene(), today);
        return ApiResponse.ok(result);
    }

    /** D07：手工调整候选（无状态重算 systemHard + 食材安全）。 */
    @PutMapping("/recommendations/candidates")
    public ApiResponse<RecommendationEngine.AdjustmentResult> adjust(
            @RequestBody(required = false) RecommendationRequests.Adjust request) {
        String familyId = CurrentUserContext.requireFamilyId();
        if (request == null || request.recipeIds() == null || request.recipeIds().isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS);
        }
        return ApiResponse.ok(engine.adjust(familyId, request.recipeIds(), LocalDate.now()));
    }

    // ==================================================================
    // D09 / D10 · AI P1 降级（v1.8.0 裁定 5：统一 42201 stub）
    // ==================================================================

    /** D09：AI 菜品生成 —— stub，42201（与 InventoryController 同口径）。 */
    @PostMapping("/ai/recipe-generate")
    public ApiResponse<Map<String, Object>> recipeGenerate() {
        requireAiAvailable();
        throw new ApiException(ErrorCode.AI_UNAVAILABLE);
    }

    /** D10：食材替代建议 —— stub，42201。 */
    @PostMapping("/ai/substitute")
    public ApiResponse<Map<String, Object>> substitute() {
        requireAiAvailable();
        throw new ApiException(ErrorCode.AI_UNAVAILABLE);
    }

    /** 与 InventoryController#requireAiAvailable 同语义：AI 关闭或开启都返回 42201。 */
    private void requireAiAvailable() {
        CurrentUserContext.require();
        if (!aiEnabled) {
            throw new ApiException(ErrorCode.AI_UNAVAILABLE);
        }
        log.trace("AI endpoint called with aiEnabled={}; capability is a stub", aiEnabled);
        throw new ApiException(ErrorCode.AI_UNAVAILABLE);
    }
}
