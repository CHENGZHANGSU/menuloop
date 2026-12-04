package com.menuloop.inventory.dto;

import com.menuloop.domain.enums.BatchSource;
import com.menuloop.domain.enums.BatchState;
import com.menuloop.domain.enums.IngredientCategory;
import com.menuloop.domain.enums.StorageLocation;
import com.menuloop.domain.enums.StorageStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 库存批次响应视图（契约 {@code 01} §2.4 / {@code 02} §C）。
 *
 * <p>逐字段对齐契约示例，字段一个不多一个不少：
 * <pre>
 * { id, ingredientId, ingredientName, category, quantity, unit, expiryDate,
 *   storageStatus, storageLocation, state, source, remainingDays, createdAt }
 * </pre>
 *
 * <h3>类型约定</h3>
 * <ul>
 *   <li>{@code quantity} 用 {@link BigDecimal}：全局 {@code JacksonConfig} 序列化为十进制字符串（铁律 6），
 *       <b>禁止</b>改成 double 或在 DTO 里预先转成 String（会让内部方法拿不到数值）。</li>
 *   <li>{@code remainingDays} 是 {@code long}（天数本来就是 JSON number），已过期为负数、不截断到 0。</li>
 *   <li>{@code unit} 用 {@code Unit#wire()} 字符串（{@code g}/{@code pc}/{@code L}），
 *       而不是枚举名 {@code G}/{@code PC}/{@code L}。</li>
 *   <li>{@code storageStatus} 对非 {@code ACTIVE} 批次为 {@code null}（契约 {@code 04} §1：
 *       「{@code batch.state != ACTIVE → RETURN null // 不参与}」），但<b>字段依然存在</b>，
 *       因为契约要求每个 Batch 响应都含此字段。</li>
 * </ul>
 */
public record BatchView(
        String id,
        String ingredientId,
        String ingredientName,
        IngredientCategory category,
        BigDecimal quantity,
        String unit,
        LocalDate expiryDate,
        StorageStatus storageStatus,
        StorageLocation storageLocation,
        BatchState state,
        BatchSource source,
        long remainingDays,
        OffsetDateTime createdAt
) {
}
