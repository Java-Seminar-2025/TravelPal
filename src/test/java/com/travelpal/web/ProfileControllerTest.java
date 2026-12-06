package com.travelpal.web;

import com.travelpal.entity.Plan;
import com.travelpal.entity.User;
import com.travelpal.repository.PlanRepository;
import com.travelpal.repository.UserRepository;
import com.travelpal.service.GamificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProfileControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PlanRepository planRepository;

    @Autowired
    private GamificationService gamificationService;

    @BeforeEach
    void setUp() {
        User u = new User();
        u.setUsername("profile_tester");
        u.setEmail("profile@example.com");
        u.setPasswordHash("{noop}unused");
        u.setRole(User.Role.USER);
        u.setXp(250);
        userRepository.saveAndFlush(u);
    }

    @Test
    void anonymousUserIsRedirectedToLogin() throws Exception {
        mockMvc.perform(get("/profile"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    void authenticatedUserSeesProfileLevelProgressAndBadges() throws Exception {
        mockMvc.perform(get("/profile").with(user("profile_tester").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(view().name("profile"))
                .andExpect(model().attributeExists("user", "levelProgress", "plansCount", "badges"));
    }

    @Test
    void profileEndpointPopulatesSummaryBadgesLeaderboardAndActivities() throws Exception {
        User user = new User();
        user.setUsername("profile_full_tester");
        user.setEmail("profile_full@example.com");
        user.setPasswordHash("{noop}unused");
        user.setRole(User.Role.USER);
        user.setXp(120);
        User saved = userRepository.save(user);

        Plan plan = new Plan();
        plan.setOwner(saved);
        plan.setTitle("Dubrovnik Old Town");
        plan.setCity("Dubrovnik");
        plan.setDays(2);
        plan.setVisibility(Plan.Visibility.PUBLIC);
        planRepository.save(plan);

        gamificationService.recordActivity(saved, "PLAN_CREATED", "Created plan 'Dubrovnik Old Town'", 30);

        mockMvc.perform(get("/profile").with(user("profile_full_tester").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(view().name("profile"))
                .andExpect(model().attributeExists(
                        "user",
                        "levelProgress",
                        "badges",
                        "unlockedBadgesCount",
                        "totalBadgesCount",
                        "plansCount",
                        "distinctCitiesCount",
                        "leaderboard",
                        "activities"
                ))
                .andExpect(model().attribute("plansCount", 1))
                .andExpect(model().attribute("distinctCitiesCount", 1L))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("XP Leaderboard")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Recent Activity")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Dubrovnik Old Town")));
    }
}