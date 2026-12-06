package com.travelpal.web;

import com.travelpal.entity.Plan;
import com.travelpal.entity.PlanItem;
import com.travelpal.entity.User;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

import static org.hamcrest.Matchers.empty;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Days while playing a plan: only stops up to the current day can be checked in, "continue with the next day"
 * unlocks it early, and every midnight (a new date sent by the browser) moves one day forward.
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdventureDaysTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);

    @Autowired
    MockMvc mockMvc;
    @Autowired
    PlanRepository planRepository;
    @Autowired
    UserRepository userRepository;

    private Plan plan;
    private PlanItem day1Stop;
    private PlanItem day2Stop;
    private PlanItem day3Stop;

    @BeforeEach
    void setUp() {
        User explorer = new User();
        explorer.setUsername("explorer");
        explorer.setEmail("explorer@example.com");
        explorer.setPasswordHash("{noop}unused");
        userRepository.save(explorer);

        plan = new Plan();
        plan.setOwner(explorer);
        plan.setTitle("Split in 3 days");
        plan.setCity("Split");
        plan.setDays(3);
        day1Stop = addStop("Diocletian's Palace", 43.508505, 16.440249, 1);
        day2Stop = addStop("Riva Promenade", 43.507797, 16.438172, 2);
        day3Stop = addStop("Prva vidilica", 43.507706, 16.430328, 3);
        planRepository.saveAndFlush(plan);
    }

    @Test
    void stopsOfALaterDayCannotBeCheckedInYet() throws Exception {
        checkIn(day2Stop, MONDAY)
                .andExpect(status().isConflict());

        progress(MONDAY)
                .andExpect(jsonPath("$.currentDay").value(1))
                .andExpect(jsonPath("$.visitedItemIds", empty()));
    }

    @Test
    void continueWithTheNextDayUnlocksItsStopsToday() throws Exception {
        checkIn(day1Stop, MONDAY).andExpect(status().isOk());

        mockMvc.perform(post(base() + "/next-day").param("today", MONDAY.toString()).with(csrf()).with(user("explorer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentDay").value(2));
        checkIn(day2Stop, MONDAY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visitedCount").value(2));
    }

    @Test
    void midnightStartsTheNextDay() throws Exception {
        checkIn(day1Stop, MONDAY);

        progress(MONDAY.plusDays(1)).andExpect(jsonPath("$.currentDay").value(2));
        checkIn(day2Stop, MONDAY.plusDays(1)).andExpect(status().isOk());
    }

    @Test
    void afterMergingDay2IntoToday_tomorrowIsDay3_andTheDayNeverGoesPastTheLastOne() throws Exception {
        checkIn(day1Stop, MONDAY);
        mockMvc.perform(post(base() + "/next-day").param("today", MONDAY.toString()).with(csrf()).with(user("explorer")));

        progress(MONDAY.plusDays(1)).andExpect(jsonPath("$.currentDay").value(3));
        progress(MONDAY.plusDays(10)).andExpect(jsonPath("$.currentDay").value(3));
    }

    @Test
    void skippedStopsOfEarlierDaysCanStillBeVisited() throws Exception {
        // Monday: skip day 1's stop and go straight on to day 2.
        mockMvc.perform(post(base() + "/next-day").param("today", MONDAY.toString()).with(csrf()).with(user("explorer")))
                .andExpect(jsonPath("$.currentDay").value(2));

        // Tuesday is day 3: the skipped day-1 stop and today's stop can both be checked in.
        checkIn(day1Stop, MONDAY.plusDays(1)).andExpect(status().isOk());
        checkIn(day3Stop, MONDAY.plusDays(1)).andExpect(status().isOk());
    }

    @Test
    void noNextDayAfterTheLastDay() throws Exception {
        checkIn(day1Stop, MONDAY);
        progress(MONDAY.plusDays(2)).andExpect(jsonPath("$.currentDay").value(3));

        mockMvc.perform(post(base() + "/next-day").param("today", MONDAY.plusDays(2).toString())
                        .with(csrf()).with(user("explorer")))
                .andExpect(status().isConflict());
    }

    @Test
    void startOverGoesBackToDay1() throws Exception {
        checkIn(day1Stop, MONDAY);
        mockMvc.perform(post(base() + "/next-day").param("today", MONDAY.toString()).with(csrf()).with(user("explorer")));

        mockMvc.perform(delete(base() + "/progress").with(csrf()).with(user("explorer")))
                .andExpect(jsonPath("$.currentDay").value(1))
                .andExpect(jsonPath("$.visitedCount").value(0));
    }

    // --- helpers ---

    private ResultActions checkIn(PlanItem stop, LocalDate today) throws Exception {
        return mockMvc.perform(post(base() + "/items/" + stop.getId() + "/check-in").with(csrf()).with(user("explorer"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"latitude\": " + stop.getLatitude() + ", \"longitude\": " + stop.getLongitude()
                        + ", \"today\": \"" + today + "\"}"));
    }

    private ResultActions progress(LocalDate today) throws Exception {
        return mockMvc.perform(get(base() + "/progress").param("today", today.toString()).with(user("explorer")));
    }

    private String base() {
        return "/api/plans/" + plan.getId();
    }

    private PlanItem addStop(String name, double lat, double lon, int day) {
        PlanItem item = new PlanItem();
        item.setPlan(plan);
        item.setName(name);
        item.setLatitude(lat);
        item.setLongitude(lon);
        item.setDayNumber(day);
        item.setOrderIndex(1);
        plan.getPlanItems().add(item);
        return item;
    }
}
