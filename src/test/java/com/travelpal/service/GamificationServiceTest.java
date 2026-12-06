package com.travelpal.service;

import com.travelpal.dto.BadgeProgress;
import com.travelpal.dto.LeaderboardEntry;
import com.travelpal.dto.LevelProgress;
import com.travelpal.entity.BadgeType;
import com.travelpal.entity.Plan;
import com.travelpal.entity.User;
import com.travelpal.entity.UserActivity;
import com.travelpal.repository.PlanRepository;
import com.travelpal.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
class GamificationServiceTest {

    @Autowired
    private GamificationService gamificationService;

    @Autowired
    private PlanRepository planRepository;

    @Autowired
    private UserRepository userRepository;

    private Plan buildPlan(User owner, String title, String city, Plan.Visibility visibility) {
        Plan plan = new Plan();
        plan.setOwner(owner);
        plan.setTitle(title);
        plan.setCity(city);
        plan.setDays(1);
        plan.setVisibility(visibility);
        return planRepository.save(plan);
    }

    @Test
    void calculatesLevelsAndProgressAccurateToThresholds() {
        LevelProgress start = gamificationService.calculateProgress(0);
        assertThat(start.level()).isEqualTo(1);
        assertThat(start.title()).isEqualTo("Daytripper");
        assertThat(start.progressPercent()).isZero();

        LevelProgress levelTwo = gamificationService.calculateProgress(250);
        assertThat(levelTwo.level()).isEqualTo(2);
        assertThat(levelTwo.title()).isEqualTo("City Scout");
        assertThat(levelTwo.xpIntoLevel()).isEqualTo(50);
        assertThat(levelTwo.xpNeededForNextLevel()).isEqualTo(300);
    }

    @Test
    void awardsXpAndPersistsOnUser() {
        User user = new User();
        user.setUsername("xp_tester");
        user.setEmail("xp@example.com");
        user.setPasswordHash("{noop}unused");
        user.setRole(User.Role.USER);
        user.setXp(180);
        User saved = userRepository.save(user);

        LevelProgress progress = gamificationService.awardXp(saved.getId(), 50);

        assertThat(progress.xp()).isEqualTo(230);
        assertThat(progress.level()).isEqualTo(2);
        assertThat(userRepository.findById(saved.getId()).orElseThrow().getXp()).isEqualTo(230);
    }

    @Test
    void awardsPlanBadgesOnceAndAddsBonusXp() {
        User user = new User();
        user.setUsername("badge_tester");
        user.setEmail("badge@example.com");
        user.setPasswordHash("{noop}unused");
        user.setRole(User.Role.USER);
        user.setXp(0);
        User saved = userRepository.save(user);

        buildPlan(saved, "Split Walk", "Split", Plan.Visibility.PUBLIC);
        gamificationService.awardXp(saved.getId(), 50);

        // Prvi poziv dodjeljuje nove bedževe
        List<BadgeType> firstPass = gamificationService.evaluateBadges(saved.getId());
        assertThat(firstPass).containsExactlyInAnyOrder(BadgeType.FIRST_PLAN, BadgeType.PUBLIC_CREATOR);

        // Drugi poziv ne smije duplicirati postojeće bedževe ni bonus XP
        List<BadgeType> secondPass = gamificationService.evaluateBadges(saved.getId());
        assertThat(secondPass).isEmpty();

        List<BadgeProgress> badges = gamificationService.getBadgesForUsername("badge_tester");
        BadgeProgress firstPlan = badges.stream()
                .filter(b -> b.type() == BadgeType.FIRST_PLAN)
                .findFirst()
                .orElseThrow();
        BadgeProgress publicCreator = badges.stream()
                .filter(b -> b.type() == BadgeType.PUBLIC_CREATOR)
                .findFirst()
                .orElseThrow();
        BadgeProgress architect = badges.stream()
                .filter(b -> b.type() == BadgeType.ARCHITECT)
                .findFirst()
                .orElseThrow();

        assertThat(firstPlan.unlocked()).isTrue();
        assertThat(firstPlan.awardedAt()).isNotNull();
        assertThat(publicCreator.unlocked()).isTrue();
        assertThat(publicCreator.awardedAt()).isNotNull();
        assertThat(architect.unlocked()).isFalse();
        assertThat(architect.awardedAt()).isNull();

        // 50 (awardXp) + 20 (FIRST_PLAN) + 30 (PUBLIC_CREATOR) = 100 XP
        assertThat(userRepository.findById(saved.getId()).orElseThrow().getXp()).isEqualTo(100);
    }

    @Test
    void unlocksArchitectGlobetrotterAndLevelTwoBadgesWhenCriteriaAreMet() {
        User user = new User();
        user.setUsername("explorer_tester");
        user.setEmail("explorer@example.com");
        user.setPasswordHash("{noop}unused");
        user.setRole(User.Role.USER);
        user.setXp(200);
        User saved = userRepository.save(user);

        buildPlan(saved, "Split Day", "Split", Plan.Visibility.PRIVATE);
        buildPlan(saved, "Zagreb Trip", "Zagreb", Plan.Visibility.PRIVATE);
        buildPlan(saved, "Zadar Weekend", "Zadar", Plan.Visibility.PRIVATE);

        gamificationService.evaluateBadges(saved.getId());

        List<BadgeProgress> badges = gamificationService.getBadgesForUsername("explorer_tester");
        List<BadgeType> unlockedTypes = badges.stream()
                .filter(BadgeProgress::unlocked)
                .map(BadgeProgress::type)
                .toList();

        assertThat(unlockedTypes).contains(
                BadgeType.FIRST_PLAN,
                BadgeType.ARCHITECT,
                BadgeType.GLOBETROTTER,
                BadgeType.LEVEL_TWO
        );
    }

    @Test
    void buildsLeaderboardSortedByXpDescendingWithCurrentUserFlag() {
        User first = new User();
        first.setUsername("top_explorer");
        first.setEmail("top@example.com");
        first.setPasswordHash("{noop}unused");
        first.setRole(User.Role.USER);
        first.setXp(500);
        userRepository.save(first);

        User second = new User();
        second.setUsername("mid_traveler");
        second.setEmail("mid@example.com");
        second.setPasswordHash("{noop}unused");
        second.setRole(User.Role.USER);
        second.setXp(220);
        userRepository.save(second);

        List<LeaderboardEntry> board = gamificationService.getLeaderboard("mid_traveler", 10);

        assertThat(board).isNotEmpty();
        assertThat(board.get(0).username()).isEqualTo("top_explorer");
        assertThat(board.get(0).rank()).isEqualTo(1);
        assertThat(board.get(0).xp()).isEqualTo(500);
        assertThat(board.get(0).currentUser()).isFalse();

        LeaderboardEntry midEntry = board.stream()
                .filter(e -> e.username().equals("mid_traveler"))
                .findFirst()
                .orElseThrow();
        assertThat(midEntry.currentUser()).isTrue();
        assertThat(midEntry.level()).isEqualTo(2);
    }

    @Test
    void recordsAndFetchesRecentActivitiesInDescendingOrder() {
        User user = new User();
        user.setUsername("activity_tester");
        user.setEmail("activity@example.com");
        user.setPasswordHash("{noop}unused");
        user.setRole(User.Role.USER);
        user.setXp(0);
        User saved = userRepository.save(user);

        gamificationService.recordActivity(saved, "PLAN_CREATED", "Created plan 'Split Walk'", 30);
        gamificationService.recordActivity(saved, "BADGE_EARNED", "Earned badge 'First Steps'", 20);

        List<UserActivity> activities = gamificationService.getRecentActivities("activity_tester", 10);

        assertThat(activities).hasSize(2);
        assertThat(activities.get(0).getDescription()).isEqualTo("Earned badge 'First Steps'");
        assertThat(activities.get(0).getXpDelta()).isEqualTo(20);
        assertThat(activities.get(1).getDescription()).isEqualTo("Created plan 'Split Walk'");
        assertThat(activities.get(1).getXpDelta()).isEqualTo(30);
    }
}