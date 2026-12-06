package com.travelpal.repository;

import com.travelpal.entity.UserBadge;
import com.travelpal.entity.UserBadgeId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface UserBadgeRepository extends JpaRepository<UserBadge, UserBadgeId> {

    List<UserBadge> findAllByIdUserIdOrderByAwardedAtAsc(UUID userId);

    boolean existsByIdUserIdAndIdBadgeCode(UUID userId, String badgeCode);
}