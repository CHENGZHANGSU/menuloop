package com.menuloop.execution.dto;

import java.util.List;

/**
 * 餐食执行的请求体（契约 {@code 02} §F）。
 *
 * <p><b>铁律 3</b>：无 {@code familyId}；<b>无 {@code assigneeId}</b>
 * （{@code /tasks/{mealId}/claim} 的「认领人 = 调用者本人」）。
 */
public final class ExecutionRequests {

    private ExecutionRequests() {
    }

    /** 消耗量输入行。 */
    public record ConsumptionInput(String ingredientId, String quantity, String unit) {
    }

    /**
     * {@code POST /api/meals/{id}/complete}。
     *
     * @param consumptions <b>可省略</b>（v1.10.0 F-b）：省略/空数组 → 服务端按配方用量推导，
     *                     <b>不乘 {@code expectedDiners}</b>（{@code 04} §11.1）
     */
    public record Complete(List<ConsumptionInput> consumptions) {
    }
}
