package com.travelpal.dto;

import com.travelpal.entity.BadgeType;

import java.time.LocalDateTime;

public record BadgeProgress(
        BadgeType type,
        String code,
        String title,
        String description,
        String icon,
        int bonusXp,
        boolean unlocked,
        LocalDateTime awardedAt
) {
}