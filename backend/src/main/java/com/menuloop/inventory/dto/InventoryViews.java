package com.menuloop.inventory.dto;

import java.util.List;

/** 库存接口的响应载体（契约 {@code 02} §C / §D）。 */
public final class InventoryViews {

    private InventoryViews() {
    }

    /** 分页信封（契约 {@code 02} §0：{@code {items,page,size,total}}）。 */
    public record Page<T>(List<T> items, int page, int size, long total) {
    }

    /** {@code GET /api/inventory/expiring}（C04/C05）。 */
    public record Expiring(List<BatchView> expired, List<BatchView> nearExpiry) {
    }

    /** 食材主数据条目（契约 {@code 02} §D）。 */
    public record IngredientView(
            String id,
            String name,
            com.menuloop.domain.enums.IngredientCategory category,
            String defaultUnit
    ) {
    }

    /** {@code POST /api/inventory} / {@code PUT /api/inventory/batch/{id}} 的响应。 */
    public record BatchEnvelope(BatchView batch) {
    }

    /** {@code DELETE /api/inventory/batch/{id}} 的响应。 */
    public record Ok(boolean ok) {
    }

    /** {@code POST /api/inventory/parse-natural} 的解析项。 */
    public record ParsedItem(
            String ingredientName,
            String quantity,
            String unit,
            String expiryDate,
            double confidence
    ) {
    }

    /** {@code POST /api/inventory/parse-natural} 的响应（AI 关闭时整个端点返回 42201，此形状仅参考）。 */
    public record ParseResult(List<ParsedItem> items, boolean requiresConfirmation) {
    }

    /** {@code POST /api/inventory/voice-to-text} 的响应（AI 关闭时整个端点返回 42201）。 */
    public record VoiceResult(String text) {
    }
}
