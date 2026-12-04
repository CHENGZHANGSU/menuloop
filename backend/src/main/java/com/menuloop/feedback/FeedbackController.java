package com.menuloop.feedback;

import com.menuloop.common.ApiException;
import com.menuloop.common.ApiResponse;
import com.menuloop.common.ErrorCode;
import com.menuloop.domain.enums.Role;
import com.menuloop.feedback.dto.FeedbackRequests;
import com.menuloop.feedback.dto.FeedbackViews;
import com.menuloop.security.CurrentUser;
import com.menuloop.security.CurrentUserContext;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 反馈 HTTP 接口（契约 {@code 02} §G · v1.11.0，需求 G01–G09）。
 *
 * <h3>权限矩阵（G-e / A5 裁定）</h3>
 * <ul>
 *   <li>写操作（POST/PUT/DELETE）：家庭成员；PUT/DELETE 只可改自己的评价，否则 40301。</li>
 *   <li>GET /feedback/member/{memberId}：<b>本人或 ADMIN</b>，否则 40301；
 *       家庭透明查看走聚合的 /feedback/family/preferences（不含个人明细）。</li>
 *   <li>其余读端点：家庭成员即可。</li>
 * </ul>
 *
 * <p><b>铁律 3</b>：familyId 只从 {@link CurrentUserContext#requireFamilyId()} 取；
 * 请求体与路径都没有 familyId。
 */
@RestController
@RequestMapping("/api")
public class FeedbackController {

    private final FeedbackService feedbackService;
    private final FeedbackQueryService queryService;

    public FeedbackController(FeedbackService feedbackService, FeedbackQueryService queryService) {
        this.feedbackService = feedbackService;
        this.queryService = queryService;
    }

    /** G01/G02：提交评价（upsert）+ 派生记忆副作用。 */
    @PostMapping("/feedback")
    public ApiResponse<FeedbackViews.FeedbackEnvelope> submit(
            @RequestBody(required = false) FeedbackRequests.Create request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        String familyId = CurrentUserContext.requireFamilyId();
        String memberId = CurrentUserContext.requireUserId();
        if (request == null) {
            throw new ApiException(ErrorCode.INVALID_PARAMETERS);
        }
        return ApiResponse.ok(feedbackService.submit(familyId, memberId, request, idemKey));
    }

    /** G08：修改自己的评价（三个字段可选，reason:null 是清空而非解除）。 */
    @PutMapping("/feedback/{feedbackId}")
    public ApiResponse<FeedbackViews.FeedbackEnvelope> update(
            @PathVariable("feedbackId") String feedbackId,
            @RequestBody(required = false) FeedbackRequests.Update request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        String familyId = CurrentUserContext.requireFamilyId();
        String memberId = CurrentUserContext.requireUserId();
        FeedbackRequests.Update body = request == null
                ? new FeedbackRequests.Update(null, null, null) : request;
        return ApiResponse.ok(feedbackService.update(familyId, memberId, feedbackId, body, idemKey));
    }

    /** G-a：解除评价 = DELETE（幂等，重复返回 ok:true）+ 删除派生记忆。 */
    @DeleteMapping("/feedback/{feedbackId}")
    public ApiResponse<FeedbackViews.Ok> delete(
            @PathVariable("feedbackId") String feedbackId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idemKey) {
        String familyId = CurrentUserContext.requireFamilyId();
        String memberId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(feedbackService.delete(familyId, memberId, feedbackId, idemKey));
    }

    /** G03：个人口味记忆。本人或 ADMIN 可读，他人 40301（G-e）。 */
    @GetMapping("/feedback/member/{memberId}")
    public ApiResponse<FeedbackViews.MemberItems> member(@PathVariable("memberId") String memberId) {
        String familyId = CurrentUserContext.requireFamilyId();
        CurrentUser caller = CurrentUserContext.require();
        if (!caller.userId().equals(memberId) && caller.role() != Role.ADMIN) {
            throw new ApiException(ErrorCode.FAMILY_ISOLATED);
        }
        return ApiResponse.ok(queryService.byMember(familyId, memberId));
    }

    /** G04 / G-i：家庭偏好聚合（含 takingABreak）。 */
    @GetMapping("/feedback/family/preferences")
    public ApiResponse<FeedbackViews.FamilyPreferences> familyPreferences() {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(queryService.familyPreferences(familyId, LocalDate.now()));
    }

    /** G07：菜品历史评价提示（memberName 服务端批量取）。 */
    @GetMapping("/feedback/hints/{recipeId}")
    public ApiResponse<FeedbackViews.Hints> hints(@PathVariable("recipeId") String recipeId) {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(queryService.hints(familyId, recipeId));
    }

    /** G09：成员×菜品可视化矩阵（只含有评价的单元格）。 */
    @GetMapping("/feedback/visualization")
    public ApiResponse<FeedbackViews.Visualization> visualization() {
        String familyId = CurrentUserContext.requireFamilyId();
        return ApiResponse.ok(queryService.visualization(familyId));
    }
}
