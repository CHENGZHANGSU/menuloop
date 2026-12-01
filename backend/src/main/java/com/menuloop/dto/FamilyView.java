package com.menuloop.dto;

import java.time.OffsetDateTime;

/**
 * 家庭对外视图（契约 {@code 01} §2.2）。
 *
 * <p>{@code currentCycleId} 无进行中周期时为 null，前端据此决定是否显示「继续投票」。
 */
public record FamilyView(
        String id,
        String name,
        String inviteCode,
        boolean isDemo,
        String currentCycleId,
        OffsetDateTime createdAt
) {
}
