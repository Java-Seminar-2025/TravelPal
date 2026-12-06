package com.travelpal.entity;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.Optional;

@Getter
@RequiredArgsConstructor
public enum BadgeType {
    FIRST_PLAN("FIRST_PLAN", "First Steps", "Created your first travel plan.", "🗺️", 20),
    PUBLIC_CREATOR("PUBLIC_CREATOR", "Community Guide", "Published a public travel plan.", "🌍", 30),
    ARCHITECT("ARCHITECT", "Route Architect", "Created at least 3 travel plans.", "🏛️", 50),
    GLOBETROTTER("GLOBETROTTER", "Globetrotter", "Planned trips across 3 different cities.", "✈️", 60),
    LEVEL_TWO("LEVEL_TWO", "City Scout", "Reached Level 2 (200+ XP).", "⭐", 0);

    private final String code;
    private final String title;
    private final String description;
    private final String icon;
    private final int bonusXp;

    public static Optional<BadgeType> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(b -> b.code.equalsIgnoreCase(code.trim()))
                .findFirst();
    }
}