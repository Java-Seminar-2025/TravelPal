package com.travelpal.web;

import com.travelpal.entity.Plan;
import com.travelpal.entity.PlanItem;
import com.travelpal.entity.User;
import com.travelpal.repository.PlanRepository;
import com.travelpal.repository.UserRepository;
import com.travelpal.service.AttractionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Viewing a plan and editing it are separate: the plan page has no editing tools, and editing is
 * step 1 (details, /plans/{id}/edit) then step 2 (places, /plans/{id}/edit/places).
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PlanEditFlowTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    PlanRepository planRepository;
    @Autowired
    UserRepository userRepository;

    @MockitoBean
    AttractionService attractionService;   // no OpenStreetMap calls in tests

    private Plan plan;

    @BeforeEach
    void setUp() {
        User owner = new User();
        owner.setUsername("explorer");
        owner.setEmail("explorer@example.com");
        owner.setPasswordHash("{noop}unused");
        userRepository.save(owner);

        plan = new Plan();
        plan.setOwner(owner);
        plan.setTitle("Split Weekend");
        plan.setCity("Split");
        plan.setDays(1);
        PlanItem stop = new PlanItem();
        stop.setPlan(plan);
        stop.setName("Riva Promenade");
        stop.setLatitude(43.5078);
        stop.setLongitude(16.4382);
        stop.setDayNumber(1);
        stop.setOrderIndex(1);
        plan.getPlanItems().add(stop);
        planRepository.saveAndFlush(plan);
    }

    @Test
    void viewingAPlanShowsNoEditingTools_evenForTheOwner() throws Exception {
        mockMvc.perform(get("/plans/" + plan.getId()).with(user("explorer")))
                .andExpect(status().isOk())
                .andExpect(view().name("plans/detail"))
                .andExpect(content().string(containsString("data-editing=\"false\"")))
                .andExpect(content().string(not(containsString("Add a place"))))
                .andExpect(content().string(not(containsString(">Remove<"))))
                .andExpect(content().string(containsString("/plans/" + plan.getId() + "/edit")));   // the Edit button
    }

    @Test
    void placesStepHasTheEditingTools() throws Exception {
        mockMvc.perform(get("/plans/" + plan.getId() + "/edit/places").with(user("explorer")))
                .andExpect(status().isOk())
                .andExpect(view().name("plans/places"))
                .andExpect(content().string(containsString("data-editing=\"true\"")))
                .andExpect(content().string(containsString("Add a place")))
                .andExpect(content().string(containsString(">Remove<")));
    }

    @Test
    void creatingAPlanContinuesWithItsPlaces() throws Exception {
        mockMvc.perform(post("/plans").with(csrf()).with(user("explorer"))
                        .param("title", "Pisa Day").param("city", "Pisa")
                        .param("cityLatitude", "43.7159").param("cityLongitude", "10.4019")
                        .param("days", "1").param("visibility", "PRIVATE"))
                .andExpect(redirectedUrlPattern("/plans/*/edit/places"));
    }

    @Test
    void removingAPlaceStaysOnThePlacesStep() throws Exception {
        PlanItem stop = plan.getPlanItems().get(0);
        mockMvc.perform(post("/plans/" + plan.getId() + "/items/" + stop.getId() + "/delete").with(csrf()).with(user("explorer")))
                .andExpect(header().string("Location", endsWith("/plans/" + plan.getId() + "/edit/places")));
    }
}
