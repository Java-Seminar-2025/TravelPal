package com.travelpal.web;

import com.travelpal.entity.Adventure;
import com.travelpal.entity.Plan;
import com.travelpal.entity.PlanItem;
import com.travelpal.entity.User;
import com.travelpal.repository.AdventureRepository;
import com.travelpal.repository.PlanRepository;
import com.travelpal.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Checking in at the stops of a plan: distance rule, per-user progress, completing a plan, permissions. */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdventureApiTest {

    // Two stops in Split, about 115 m apart.
    private static final double PALACE_LAT = 43.508505, PALACE_LON = 16.440249;
    private static final double STATUE_LAT = 43.509432, STATUE_LON = 16.440794;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    PlanRepository planRepository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    AdventureRepository adventureRepository;

    private final RequestPostProcessor owner = user("explorer").roles("USER");
    private final RequestPostProcessor other = user("visitor").roles("USER");

    private User explorer;
    private Plan plan;
    private PlanItem palace;
    private PlanItem statue;

    @BeforeEach
    void setUp() {
        explorer = saveUser("explorer");
        saveUser("visitor");
        plan = new Plan();
        plan.setOwner(explorer);
        plan.setTitle("Split Walk");
        plan.setCity("Split");
        plan.setDays(1);
        plan.setVisibility(Plan.Visibility.PUBLIC);
        palace = addStop("Diocletian's Palace", PALACE_LAT, PALACE_LON, 1);
        statue = addStop("Grgur Ninski", STATUE_LAT, STATUE_LON, 2);
        planRepository.saveAndFlush(plan);
    }

    @Test
    void checkInNearAStopMarksItVisited() throws Exception {
        checkIn(owner, palace, PALACE_LAT + 0.0001, PALACE_LON)   // ~11 m away
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visitedItemIds", contains(palace.getId().toString())))
                .andExpect(jsonPath("$.visitedCount").value(1))
                .andExpect(jsonPath("$.totalCount").value(2))
                .andExpect(jsonPath("$.completed").value(false));
    }

    @Test
    void checkInFromTooFarAwayIsRejected() throws Exception {
        checkIn(owner, palace, STATUE_LAT, STATUE_LON)   // standing at the statue, ~115 m from the palace
                .andExpect(status().is(422));

        mockMvc.perform(get(progressUrl()).with(owner))
                .andExpect(jsonPath("$.visitedItemIds", empty()));
    }

    @Test
    void checkingInTwiceCountsOnce() throws Exception {
        checkIn(owner, palace, PALACE_LAT, PALACE_LON).andExpect(status().isOk());
        checkIn(owner, palace, PALACE_LAT, PALACE_LON)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visitedCount").value(1));
    }

    @Test
    void visitingEveryStopCompletesTheAdventure() throws Exception {
        checkIn(owner, palace, PALACE_LAT, PALACE_LON);
        checkIn(owner, statue, STATUE_LAT, STATUE_LON)
                .andExpect(jsonPath("$.completed").value(true));

        Adventure adventure = adventureRepository.findFirstByUserIdAndPlanIdOrderByStartedAtDesc(explorer.getId(), plan.getId())
                .orElseThrow();
        assertThat(adventure.getStatus()).isEqualTo(Adventure.Status.COMPLETED);
    }

    @Test
    void progressIsPerUser() throws Exception {
        checkIn(owner, palace, PALACE_LAT, PALACE_LON);

        // Another user playing the same public plan starts with nothing visited, and can check in too.
        mockMvc.perform(get(progressUrl()).with(other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visitedItemIds", empty()));
        checkIn(other, statue, STATUE_LAT, STATUE_LON)
                .andExpect(jsonPath("$.visitedItemIds", contains(statue.getId().toString())));
    }

    @Test
    void privatePlansOfOthersCannotBePlayed() throws Exception {
        plan.setVisibility(Plan.Visibility.PRIVATE);
        planRepository.saveAndFlush(plan);

        checkIn(other, palace, PALACE_LAT, PALACE_LON).andExpect(status().isForbidden());
    }

    @Test
    void unknownStopIsNotFound() throws Exception {
        mockMvc.perform(post(progressUrl().replace("/progress", "/items/" + UUID.randomUUID() + "/check-in"))
                        .with(csrf()).with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\": 43.5, \"longitude\": 16.4}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void resetForgetsMyVisits() throws Exception {
        checkIn(owner, palace, PALACE_LAT, PALACE_LON);

        mockMvc.perform(delete(progressUrl()).with(csrf()).with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visitedItemIds", empty()));
        mockMvc.perform(get(progressUrl()).with(owner))
                .andExpect(jsonPath("$.visitedCount").value(0));
    }

    @Test
    void checkInNeedsLoginAndCsrfToken() throws Exception {
        mockMvc.perform(post(checkInUrl(palace)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\": 43.5, \"longitude\": 16.4}"))
                .andExpect(status().is3xxRedirection());   // not logged in -> login page
        mockMvc.perform(post(checkInUrl(palace)).with(owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\": 43.5, \"longitude\": 16.4}"))
                .andExpect(status().isForbidden());        // no CSRF token
    }

    // --- helpers ---

    private ResultActions checkIn(RequestPostProcessor who, PlanItem stop, double lat, double lon) throws Exception {
        return mockMvc.perform(post(checkInUrl(stop)).with(csrf()).with(who)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"latitude\": " + lat + ", \"longitude\": " + lon + "}"));
    }

    private String progressUrl() {
        return "/api/plans/" + plan.getId() + "/progress";
    }

    private String checkInUrl(PlanItem stop) {
        return "/api/plans/" + plan.getId() + "/items/" + stop.getId() + "/check-in";
    }

    private PlanItem addStop(String name, double lat, double lon, int order) {
        PlanItem item = new PlanItem();
        item.setPlan(plan);
        item.setName(name);
        item.setLatitude(lat);
        item.setLongitude(lon);
        item.setDayNumber(1);
        item.setOrderIndex(order);
        plan.getPlanItems().add(item);
        return item;
    }

    private User saveUser(String username) {
        User u = new User();
        u.setUsername(username);
        u.setEmail(username + "@example.com");
        u.setPasswordHash("{noop}unused");
        return userRepository.save(u);
    }
}
