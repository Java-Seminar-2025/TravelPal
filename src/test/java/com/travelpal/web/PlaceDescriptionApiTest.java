package com.travelpal.web;

import com.travelpal.dto.PlacePhoto;
import com.travelpal.entity.Plan;
import com.travelpal.entity.PlanItem;
import com.travelpal.entity.User;
import com.travelpal.repository.PlanRepository;
import com.travelpal.repository.UserRepository;
import com.travelpal.service.AiUnavailableException;
import com.travelpal.service.GeminiClient;
import com.travelpal.service.PhotosUnavailableException;
import com.travelpal.service.WikimediaClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /api/plans/{planId}/items/{itemId}/description and /photos: JSON, permissions, and what happens when the AI is down. */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PlaceDescriptionApiTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    PlanRepository planRepository;
    @Autowired
    UserRepository userRepository;

    @MockitoBean
    GeminiClient gemini;   // fake Gemini: no internet, no API key
    @MockitoBean
    WikimediaClient wikimedia;   // fake Wikimedia Commons

    private Plan plan;
    private PlanItem palace;

    @BeforeEach
    void setUp() {
        User owner = saveUser("explorer");
        saveUser("visitor");
        plan = new Plan();
        plan.setOwner(owner);
        plan.setTitle("Split Walk");
        plan.setCity("Split");
        plan.setDays(1);
        plan.setVisibility(Plan.Visibility.PUBLIC);
        palace = new PlanItem();
        palace.setPlan(plan);
        palace.setName("Diocletian's Palace");
        palace.setLatitude(43.508505);
        palace.setLongitude(16.440249);
        palace.setDayNumber(1);
        palace.setOrderIndex(1);
        plan.getPlanItems().add(palace);
        planRepository.saveAndFlush(plan);

        when(gemini.model()).thenReturn("gemini-3.5-flash-lite");
    }

    @Test
    void returnsTheAiDescriptionAsJson() throws Exception {
        when(gemini.isEnabled()).thenReturn(true);
        when(gemini.generate(anyString(), anyString())).thenReturn("A Roman emperor's palace from around 300 AD.");

        mockMvc.perform(get(url(palace.getId())).with(user("explorer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemId").value(palace.getId().toString()))
                .andExpect(jsonPath("$.placeName").value("Diocletian's Palace"))
                .andExpect(jsonPath("$.description").value("A Roman emperor's palace from around 300 AD."))
                .andExpect(jsonPath("$.model").value("gemini-3.5-flash-lite"))
                .andExpect(jsonPath("$.demo").value(false));
    }

    @Test
    void withoutGeminiItReturnsTheDemoText() throws Exception {
        when(gemini.isEnabled()).thenReturn(false);

        mockMvc.perform(get(url(palace.getId())).with(user("explorer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demo").value(true))
                .andExpect(jsonPath("$.description", containsString("Diocletian's Palace")));
    }

    @Test
    void otherUsersCanReadDescriptionsOfPublicPlans_butNotOfPrivateOnes() throws Exception {
        when(gemini.isEnabled()).thenReturn(false);
        mockMvc.perform(get(url(palace.getId())).with(user("visitor"))).andExpect(status().isOk());

        plan.setVisibility(Plan.Visibility.PRIVATE);
        planRepository.saveAndFlush(plan);
        mockMvc.perform(get(url(palace.getId())).with(user("visitor"))).andExpect(status().isForbidden());
    }

    @Test
    void unknownStopIsNotFound() throws Exception {
        mockMvc.perform(get(url(UUID.randomUUID())).with(user("explorer"))).andExpect(status().isNotFound());
    }

    @Test
    void whenTheAiIsDownTheAnswerIs503() throws Exception {
        when(gemini.isEnabled()).thenReturn(true);
        when(gemini.generate(anyString(), anyString())).thenThrow(new AiUnavailableException("down", null));

        mockMvc.perform(get(url(palace.getId())).with(user("explorer")))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void needsLogin() throws Exception {
        mockMvc.perform(get(url(palace.getId()))).andExpect(status().is3xxRedirection());
    }

    @Test
    void returnsThePhotosOfAStop() throws Exception {
        when(wikimedia.findPhotos(eq("Diocletian's Palace"), eq("Split"), eq(43.508505), eq(16.440249))).thenReturn(List.of(
                new PlacePhoto("https://img.test/palace.jpg", "https://commons.test/wiki/File:Palace.jpg", "Ana", "CC BY-SA 4.0")));

        mockMvc.perform(get(photosUrl(palace.getId())).with(user("visitor")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].imageUrl").value("https://img.test/palace.jpg"))
                .andExpect(jsonPath("$[0].pageUrl").value("https://commons.test/wiki/File:Palace.jpg"))
                .andExpect(jsonPath("$[0].author").value("Ana"))
                .andExpect(jsonPath("$[0].license").value("CC BY-SA 4.0"));
    }

    @Test
    void photosFollowTheSameRulesAsThePlan() throws Exception {
        mockMvc.perform(get(photosUrl(UUID.randomUUID())).with(user("explorer"))).andExpect(status().isNotFound());

        plan.setVisibility(Plan.Visibility.PRIVATE);
        planRepository.saveAndFlush(plan);
        mockMvc.perform(get(photosUrl(palace.getId())).with(user("visitor"))).andExpect(status().isForbidden());
        mockMvc.perform(get(photosUrl(palace.getId())).with(user("explorer"))).andExpect(status().isOk());
    }

    @Test
    void whenCommonsIsDownThePhotosAnswerIs503() throws Exception {
        when(wikimedia.findPhotos(anyString(), anyString(), any(), any()))
                .thenThrow(new PhotosUnavailableException("busy", null));

        mockMvc.perform(get(photosUrl(palace.getId())).with(user("explorer")))
                .andExpect(status().isServiceUnavailable());
    }

    private String photosUrl(UUID itemId) {
        return "/api/plans/" + plan.getId() + "/items/" + itemId + "/photos";
    }

    private String url(UUID itemId) {
        return "/api/plans/" + plan.getId() + "/items/" + itemId + "/description";
    }

    private User saveUser(String username) {
        User u = new User();
        u.setUsername(username);
        u.setEmail(username + "@example.com");
        u.setPasswordHash("{noop}unused");
        return userRepository.save(u);
    }
}
