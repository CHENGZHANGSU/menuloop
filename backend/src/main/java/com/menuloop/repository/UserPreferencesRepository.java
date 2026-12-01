package com.menuloop.repository;

import com.menuloop.domain.model.UserPreferences;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** 成员饮食偏好仓储（A06）。 */
public interface UserPreferencesRepository extends JpaRepository<UserPreferences, String> {

    Optional<UserPreferences> findByMemberId(String memberId);

    List<UserPreferences> findByMemberIdIn(Collection<String> memberIds);
}
