package com.travelpal.service;

import com.travelpal.dto.LevelProgress;
import com.travelpal.entity.User;
import com.travelpal.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GamificationService {

    public static final int XP_CREATE_PLAN = 30;
    public static final int XP_PUBLIC_PLAN_BONUS = 20;
    public static final int XP_PLAN_COPIED_BY_OTHER = 25;

    private static final List<Integer> LEVEL_THRESHOLDS = List.of(
            0,      // Level 1
            200,    // Level 2
            500,    // Level 3
            900,    // Level 4
            1400    // Level 5
    );

    private static final List<String> LEVEL_TITLES = List.of(
            "Daytripper",
            "City Scout",
            "Route Mapper",
            "Seasoned Traveler",
            "Master Explorer"
    );

    private final UserRepository userRepository;

    public LevelProgress calculateProgress(int rawXp) {
        int xp = Math.max(0, rawXp);
        int level = 1;

        while (level < LEVEL_THRESHOLDS.size() && xp >= LEVEL_THRESHOLDS.get(level)) {
            level++;
        }

        if (xp >= LEVEL_THRESHOLDS.get(LEVEL_THRESHOLDS.size() - 1)) {
            int lastThreshold = LEVEL_THRESHOLDS.get(LEVEL_THRESHOLDS.size() - 1);
            int extraLevels = (xp - lastThreshold) / 500;
            level = LEVEL_THRESHOLDS.size() + extraLevels;

            int minXp = lastThreshold + extraLevels * 500;
            int nextXp = minXp + 500;
            int intoLevel = xp - minXp;
            int needed = nextXp - minXp;
            int percent = Math.min(100, Math.max(0, (intoLevel * 100) / needed));

            return new LevelProgress(xp, level, titleForLevel(level), minXp, nextXp, intoLevel, needed, percent);
        }

        int minXp = LEVEL_THRESHOLDS.get(level - 1);
        int nextXp = LEVEL_THRESHOLDS.get(level);
        int intoLevel = xp - minXp;
        int needed = nextXp - minXp;
        int percent = Math.min(100, Math.max(0, (intoLevel * 100) / needed));

        return new LevelProgress(xp, level, titleForLevel(level), minXp, nextXp, intoLevel, needed, percent);
    }

    @Transactional(readOnly = true)
    public LevelProgress getProgressForUsername(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NoSuchElementException("User not found: " + username));
        int currentXp = user.getXp() != null ? user.getXp() : 0;
        return calculateProgress(currentXp);
    }

    @Transactional
    public LevelProgress awardXp(UUID userId, int points) {
        if (points <= 0) {
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new NoSuchElementException("User not found: " + userId));
            return calculateProgress(user.getXp() != null ? user.getXp() : 0);
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NoSuchElementException("User not found: " + userId));

        int updatedXp = (user.getXp() != null ? user.getXp() : 0) + points;
        user.setXp(updatedXp);
        userRepository.save(user);

        return calculateProgress(updatedXp);
    }

    private String titleForLevel(int level) {
        if (level <= LEVEL_TITLES.size()) {
            return LEVEL_TITLES.get(level - 1);
        }
        return "Master Explorer Lv." + level;
    }
}