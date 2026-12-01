package com.menuloop.dto.request;

/** 通过邀请码加入家庭（契约 {@code 02} §A，A03）。 */
public record JoinFamilyRequest(String inviteCode) {
}
