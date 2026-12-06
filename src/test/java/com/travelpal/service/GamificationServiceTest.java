package com.travelpal.service;

import com.travelpal.dto.LevelProgress;
import com.travelpal.entity.User;
import com.travelpal.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
class GamificationServiceTest {

    @Autowired
    private GamificationService gamificationService;

    @Autowired
    private UserRepository userRepository;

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
}