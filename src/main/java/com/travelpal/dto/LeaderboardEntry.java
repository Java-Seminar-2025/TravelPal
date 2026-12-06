package com.travelpal.dto;

public record LeaderboardEntry(
        int rank,
        String username,
        int level,
        String title,
        int xp,
        boolean currentUser
) {
}