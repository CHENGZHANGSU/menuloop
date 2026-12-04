package com.menuloop.decision.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 决策模块请求体（契约 {@code 02} §E · v1.9.0）。
 *
 * <p>所有字段都用<b>可空引用类型</b>接收：缺字段与非法值必须在服务层区分
 * （缺字段 → {@code 40001}；越权 → {@code 40301}），
 * 而 {= null} 的包装类型不会在反序列化阶段就抛 400 掩盖真实原因。
 */
public final class DecisionRequests {

    private DecisionRequests() {
    }

    /**
     * {@code POST /api/decisions}（E01）。
     *
     * @param recipeIds 候选菜品（{@code 03} 校验：非空，1–20，须本家庭或预置库）
     * @param memberIds 用餐成员（须全部是本家庭成员，否则 {@code 40301}）
     * @param deadline  投票截止（ISO-8601 带偏移）；早于服务器当前时间 → {@code 40007}
     */
    public record Create(
            List<String> recipeIds,
            List<String> memberIds,
            LocalDate targetDate,
            String mealType,
            OffsetDateTime deadline) {
    }

    /** {@code POST /api/decisions/{id}/votes}（E03/E06）：一次提交本人在多道菜上的票。 */
    public record SubmitVotes(List<VoteInput> votes) {
    }

    /**
     * 单条投票输入。
     *
     * @param vetoType {@code NONE}/{@code HARD}/{@code SOFT}，省略即 {@code NONE}；
     *                 {@code HARD} 仅允许来自有过敏/长期忌口的成员（契约 {@code 03}）
     * @param reason   {@code SOFT} 否决的原因（吃腻/不喜欢），进入 G 模块口味记忆
     */
    public record VoteInput(String recipeId, String choice, String vetoType, String reason) {
    }

    /** {@code POST /api/decisions/{id}/confirm}（E09）：省略 {@code recipeIds} 则用建议菜单。 */
    public record Confirm(List<String> recipeIds) {
    }
}
