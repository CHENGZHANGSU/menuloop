package com.menuloop.domain.enums;

/**
 * 角色（契约 {@code 01-领域模型与枚举.md} §1.1）。
 *
 * <p>ADMIN：家庭管理员（成员管理、库存修改、菜单确认）；
 * MEMBER：普通成员（投票、反馈）。
 */
public enum Role {
    ADMIN,
    MEMBER
}
