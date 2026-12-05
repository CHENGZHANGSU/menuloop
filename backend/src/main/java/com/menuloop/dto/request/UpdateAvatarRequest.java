package com.menuloop.dto.request;

/**
 * 更新本人头像请求。
 *
 * <p>{@code avatarUrl} 是压缩后的 data URL（{@code data:image/jpeg;base64,...}
 * 或 {@code data:image/png;base64,...}），约 256px / ≤200KB；传 null 或空串清除头像。
 */
public record UpdateAvatarRequest(String avatarUrl) {
}
