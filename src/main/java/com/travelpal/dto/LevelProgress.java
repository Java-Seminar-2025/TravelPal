package com.travelpal.dto;

public record LevelProgress(
        int xp,
        int level,
        String title,
        int currentLevelMinXp,
        int nextLevelXp,
        int xpIntoLevel,
        int xpNeededForNextLevel,
        int progressPercent
) {
}