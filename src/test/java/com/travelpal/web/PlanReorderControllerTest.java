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
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PlanReorderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlanRepository planRepository;

    @Autowired
    private UserRepository userRepository;

    private Plan plan;
    private PlanItem itemA;
    private PlanItem itemB;

    @BeforeEach
    void setUp() {
        User owner = new User();
        owner.setUsername("marko");
        owner.setEmail("marko@example.com");
        owner.setPasswordHash("{noop}unused");
        owner.setRole(User.Role.USER);
        userRepository.save(owner);

        User other = new User();
        other.setUsername("ivana");
        other.setEmail("ivana@example.com");
        other.setPasswordHash("{noop}unused");
        other.setRole(User.Role.USER);
        userRepository.save(other);

        Plan p = new Plan();
        p.setOwner(owner);
        p.setTitle("Dalmatia Coast");
        p.setCity("Split");
        p.setDays(2);
        p.setVisibility(Plan.Visibility.PUBLIC);

        itemA = new PlanItem();
        itemA.setPlan(p);
        itemA.setName("Stop A");
        itemA.setLatitude(43.5085);
        itemA.setLongitude(16.4402);
        itemA.setDayNumber(1);
        itemA.setOrderIndex(1);

        itemB = new PlanItem();
        itemB.setPlan(p);
        itemB.setName("Stop B");
        itemB.setLatitude(43.5116);
        itemB.setLongitude(16.4399);
        itemB.setDayNumber(1);
        itemB.setOrderIndex(2);

        p.getPlanItems().addAll(List.of(itemA, itemB));
        plan = planRepository.saveAndFlush(p);
    }

    @Test
    void ownerCanReorderPlanItemsViaEndpoint() throws Exception {
        String body = """
                [
                  {"itemId": "%s", "dayNumber": 1, "orderIndex": 1},
                  {"itemId": "%s", "dayNumber": 2, "orderIndex": 1}
                ]
                """.formatted(itemB.getId(), itemA.getId());

        mockMvc.perform(post("/plans/" + plan.getId() + "/items/reorder")
                        .with(csrf())
                        .with(user("marko").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        Plan saved = planRepository.findWithDetailsById(plan.getId()).orElseThrow();
        Map<UUID, PlanItem> map = saved.getPlanItems().stream()
                .collect(Collectors.toMap(PlanItem::getId, i -> i));

        assertThat(map.get(itemB.getId()).getOrderIndex()).isEqualTo(1);
        assertThat(map.get(itemA.getId()).getDayNumber()).isEqualTo(2);
    }

    @Test
    void nonOwnerGetsForbiddenAndMissingPlanGetsNotFound() throws Exception {
        String body = """
                [{"itemId": "%s", "dayNumber": 1, "orderIndex": 1}]
                """.formatted(itemA.getId());

        mockMvc.perform(post("/plans/" + plan.getId() + "/items/reorder")
                        .with(csrf())
                        .with(user("ivana").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/plans/" + UUID.randomUUID() + "/items/reorder")
                        .with(csrf())
                        .with(user("marko").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound());
    }

    @Test
    void registerRejectsInvalidEmailFormat() throws Exception {
        mockMvc.perform(post("/register")
                        .with(csrf())
                        .param("username", "valid_user")
                        .param("email", "not-a-valid-email")
                        .param("password", "secret123")
                        .param("confirmPassword", "secret123"))
                .andExpect(status().isOk())
                .andExpect(view().name("register"))
                .andExpect(model().attributeHasFieldErrors("form", "email"));
    }
}