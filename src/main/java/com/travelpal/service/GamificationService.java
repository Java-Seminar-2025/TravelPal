package com.travelpal.service;

import com.travelpal.dto.BadgeProgress;
import com.travelpal.dto.LeaderboardEntry;
import com.travelpal.dto.LevelProgress;
import com.travelpal.entity.*;
import com.travelpal.repository.PlanRepository;
import com.travelpal.repository.UserActivityRepository;
import com.travelpal.repository.UserBadgeRepository;
import com.travelpal.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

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
    private final PlanRepository planRepository;
    private final UserBadgeRepository userBadgeRepository;
    private final UserActivityRepository userActivityRepository;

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
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NoSuchElementException("User not found: " + userId));

        int currentXp = user.getXp() != null ? user.getXp() : 0;
        if (points <= 0) {
            return calculateProgress(currentXp);
        }

        int updatedXp = currentXp + points;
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

    @Transactional
    public List<BadgeType> evaluateBadges(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new NoSuchElementException("User not found: " + userId));

        long totalPlans = planRepository.countByOwnerId(userId);
        long publicPlans = planRepository.countByOwnerIdAndVisibility(userId, Plan.Visibility.PUBLIC);
        long distinctCities = planRepository.findByOwnerId(userId).stream()
                .map(Plan::getCity)
                .filter(city -> city != null && !city.isBlank())
                .map(city -> city.trim().toLowerCase())
                .distinct()
                .count();
        int currentXp = user.getXp() != null ? user.getXp() : 0;

        List<BadgeType> newlyAwarded = new ArrayList<>();

        if (totalPlans >= 1) {
            tryAward(user, BadgeType.FIRST_PLAN, newlyAwarded);
        }
        if (publicPlans >= 1) {
            tryAward(user, BadgeType.PUBLIC_CREATOR, newlyAwarded);
        }
        if (totalPlans >= 3) {
            tryAward(user, BadgeType.ARCHITECT, newlyAwarded);
        }
        if (distinctCities >= 3) {
            tryAward(user, BadgeType.GLOBETROTTER, newlyAwarded);
        }
        if (currentXp >= 200) {
            tryAward(user, BadgeType.LEVEL_TWO, newlyAwarded);
        }

        int bonusTotal = newlyAwarded.stream().mapToInt(BadgeType::getBonusXp).sum();
        if (bonusTotal > 0) {
            int updatedXp = (user.getXp() != null ? user.getXp() : 0) + bonusTotal;
            user.setXp(updatedXp);
            userRepository.save(user);
            if (updatedXp >= 200) {
                tryAward(user, BadgeType.LEVEL_TWO, newlyAwarded);
            }
        }

        for (BadgeType badge : newlyAwarded) {
            recordActivity(
                    user,
                    "BADGE_EARNED",
                    "Unlocked badge '" + badge.getTitle() + "'",
                    badge.getBonusXp()
            );
        }

        return newlyAwarded;
    }

    private void tryAward(User user, BadgeType badge, List<BadgeType> newlyAwarded) {
        if (userBadgeRepository.existsByIdUserIdAndIdBadgeCode(user.getId(), badge.getCode())) {
            return;
        }
        UserBadgeId id = new UserBadgeId(user.getId(), badge.getCode());
        UserBadge ub = new UserBadge(id, user, badge.getCode(), LocalDateTime.now());
        userBadgeRepository.save(ub);
        newlyAwarded.add(badge);
    }

    @Transactional
    public List<BadgeProgress> getBadgesForUsername(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NoSuchElementException("User not found: " + username));

        evaluateBadges(user.getId());

        Map<BadgeType, LocalDateTime> unlockedMap = new EnumMap<>(BadgeType.class);
        for (UserBadge ub : userBadgeRepository.findAllByIdUserIdOrderByAwardedAtAsc(user.getId())) {
            String code = ub.getId() != null && ub.getId().getBadgeCode() != null
                    ? ub.getId().getBadgeCode()
                    : ub.getBadgeCode();
            BadgeType.fromCode(code).ifPresent(type -> unlockedMap.putIfAbsent(type, ub.getAwardedAt()));
        }

        return Arrays.stream(BadgeType.values())
                .map(b -> new BadgeProgress(
                        b,
                        b.getCode(),
                        b.getTitle(),
                        b.getDescription(),
                        b.getIcon(),
                        b.getBonusXp(),
                        unlockedMap.containsKey(b),
                        unlockedMap.get(b)
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<LeaderboardEntry> getLeaderboard(String currentUsername, int limit) {
        List<User> topUsers = userRepository.findLeaderboardUsers(PageRequest.of(0, Math.max(1, limit)));
        List<LeaderboardEntry> result = new ArrayList<>();

        for (int i = 0; i < topUsers.size(); i++) {
            User u = topUsers.get(i);
            int userXp = u.getXp() != null ? u.getXp() : 0;
            LevelProgress progress = calculateProgress(userXp);
            boolean isCurrent = u.getUsername() != null && u.getUsername().equals(currentUsername);

            result.add(new LeaderboardEntry(
                    i + 1,
                    u.getUsername(),
                    progress.level(),
                    progress.title(),
                    userXp,
                    isCurrent
            ));
        }
        return result;
    }

    @Transactional
    public void recordActivity(User user, String activityType, String description, int xpDelta) {
        UserActivity act = new UserActivity();
        act.setUser(user);
        act.setActivityType(activityType);
        act.setDescription(description);
        act.setXpDelta(xpDelta);
        userActivityRepository.save(act);
    }

    @Transactional(readOnly = true)
    public List<UserActivity> getRecentActivities(String username, int limit) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new NoSuchElementException("User not found: " + username));
        return userActivityRepository.findByUserIdOrderByCreatedAtDesc(
                user.getId(), PageRequest.of(0, Math.max(1, limit)));
    }
}