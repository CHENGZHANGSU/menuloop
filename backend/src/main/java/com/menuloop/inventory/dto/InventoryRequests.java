package com.menuloop.inventory.dto;

import com.menuloop.domain.enums.IngredientCategory;

/**
 * 库存写请求 DTO（契约 {@code 02} §C）。
 *
 * <p>用 record 而不是 {@code Map<String,Object>}：字段形状在编译期固定，
 * 反序列化即校验类型，避免「数量字段是 number 还是 string」的歧义。
 *
 * <p>{@code quantity} 字段用 {@link String} 接收：契约规定「十进制字符串」，
 * 若声明成 {@link java.math.BigDecimal}，客户端传 JSON number 时 Jackson 会静默接受，
 * 等于放宽了契约。服务层统一解析并做精度校验（{@code > 0}、最多 3 位小数、{@code 40004}）。
 */
public final class InventoryRequests {

    private InventoryRequests() {
    }

    /** {@code POST /api/inventory}（C01/C03）。 */
    public record Create(
            String ingredientName,
            IngredientCategory category,
            String quantity,
            String unit,
            String expiryDate,
            String storageLocation
    ) {
    }

    /** {@code PUT /api/inventory/batch/{batchId}}（C02/C03）。 */
    public record Update(
            String quantity,
            String unit,
            String expiryDate,
            String storageLocation
    ) {
    }

    /** {@code POST /api/inventory/parse-natural}（C09，P1）。 */
    public record ParseNatural(String text) {
    }
}
