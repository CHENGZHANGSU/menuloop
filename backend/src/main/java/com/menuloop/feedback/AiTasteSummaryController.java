package com.menuloop.feedback;

import com.menuloop.common.ApiResponse;
import com.menuloop.feedback.dto.FeedbackViews;
import com.menuloop.security.CurrentUserContext;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 口味总结接口（契约 {@code 02} §G / {@code 04} §19.3，需求 G10，裁定 G-d）。
 *
 * <p>独立 Controller 是因为路径是 {@code /api/ai/taste-summary}，不属于
 * {@code /api/feedback} 前缀族，但实现归 G 模块。
 *
 * <p><b>G-d 核心</b>：AI 关闭（默认）时直接返回 200 + 服务端规则文本（{@code source:"RULES"}），
 * <b>不抛 42201</b>；项目当前没有 AI 客户端，enabled=true 时固定 42201。
 */
@RestController
@RequestMapping("/api")
public class AiTasteSummaryController {

    private final FeedbackQueryService queryService;

    public AiTasteSummaryController(FeedbackQueryService queryService) {
        this.queryService = queryService;
    }

    /** G10：POST /api/ai/taste-summary → {summary, source}。 */
    @PostMapping("/ai/taste-summary")
    public ApiResponse<FeedbackViews.TasteSummary> tasteSummary() {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(queryService.tasteSummary(familyId));
    }
}
