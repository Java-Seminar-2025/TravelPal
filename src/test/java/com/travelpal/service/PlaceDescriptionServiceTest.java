package com.travelpal.service;

import com.travelpal.dto.PlaceDescription;
import com.travelpal.entity.Plan;
import com.travelpal.entity.PlanItem;
import com.travelpal.entity.User;
import com.travelpal.repository.PlanRepository;
import com.travelpal.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Descriptions are generated once and reused; without Gemini a demo text is used; only viewers may read them. */
@ActiveProfiles("test")
@SpringBootTest
@Transactional
class PlaceDescriptionServiceTest {

    @Autowired
    PlaceDescriptionService service;
    @Autowired
    PlanRepository planRepository;
    @Autowired
    UserRepository userRepository;

    @MockitoBean
    GeminiClient gemini;   // fake Gemini: no internet, no API key

    private Plan plan;
    private PlanItem bridge;

    @BeforeEach
    void setUp() {
        User owner = saveUser("explorer");
        saveUser("visitor");
        plan = new Plan();
        plan.setOwner(owner);
        plan.setTitle("Florence Day");
        plan.setCity("Florence");
        plan.setDays(1);
        plan.setVisibility(Plan.Visibility.PRIVATE);
        bridge = new PlanItem();
        bridge.setPlan(plan);
        bridge.setName("Ponte Vecchio");
        bridge.setLatitude(43.768031);
        bridge.setLongitude(11.253161);
        bridge.setOsmId("r5342094");
        bridge.setDayNumber(1);
        bridge.setOrderIndex(1);
        plan.getPlanItems().add(bridge);
        planRepository.saveAndFlush(plan);

        when(gemini.model()).thenReturn("gemini-3.5-flash-lite");
    }

    @Test
    void generatesOnceWithGemini_thenReusesTheSavedText() {
        when(gemini.isEnabled()).thenReturn(true);
        when(gemini.generate(anyString(), anyString())).thenReturn("A medieval bridge lined with goldsmiths' shops.");

        PlaceDescription first = service.describe(plan.getId(), bridge.getId(), "explorer");
        PlaceDescription second = service.describe(plan.getId(), bridge.getId(), "explorer");

        assertThat(first.description()).isEqualTo("A medieval bridge lined with goldsmiths' shops.");
        assertThat(first.demo()).isFalse();
        assertThat(second.description()).isEqualTo(first.description());
        verify(gemini, times(1)).generate(anyString(), anyString());   // only one AI call
        assertThat(bridge.getAiDescriptionModel()).isEqualTo("gemini-3.5-flash-lite");
        assertThat(bridge.getAiDescriptionCreatedAt()).isNotNull();
    }

    @Test
    void thePromptNamesThePlaceTheCityAndItsPosition() {
        when(gemini.isEnabled()).thenReturn(true);
        when(gemini.generate(anyString(), anyString())).thenReturn("Text.");

        service.describe(plan.getId(), bridge.getId(), "explorer");

        ArgumentCaptor<String> instructions = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(gemini).generate(instructions.capture(), prompt.capture());
        assertThat(instructions.getValue()).contains("tour guide");
        assertThat(prompt.getValue())
                .contains("Place: Ponte Vecchio")
                .contains("City: Florence")
                .contains("43.76803, 11.25316")
                .contains("r5342094");
    }

    @Test
    void withoutGeminiADemoTextIsUsed_andReplacedOnceGeminiIsSetUp() {
        when(gemini.isEnabled()).thenReturn(false);
        PlaceDescription demo = service.describe(plan.getId(), bridge.getId(), "explorer");
        assertThat(demo.demo()).isTrue();
        assertThat(demo.description()).contains("Ponte Vecchio").contains("Demo text");
        verify(gemini, never()).generate(anyString(), anyString());

        when(gemini.isEnabled()).thenReturn(true);
        when(gemini.generate(anyString(), anyString())).thenReturn("The real description.");
        PlaceDescription real = service.describe(plan.getId(), bridge.getId(), "explorer");
        assertThat(real.demo()).isFalse();
        assertThat(real.description()).isEqualTo("The real description.");
    }

    @Test
    void whenGeminiFailsNothingIsSaved() {
        when(gemini.isEnabled()).thenReturn(true);
        when(gemini.generate(anyString(), anyString())).thenThrow(new AiUnavailableException("down", null));

        assertThatThrownBy(() -> service.describe(plan.getId(), bridge.getId(), "explorer"))
                .isInstanceOf(AiUnavailableException.class);
        assertThat(bridge.getAiDescription()).isNull();   // next visit tries again
    }

    @Test
    void onlyPeopleWhoMayViewThePlanGetDescriptions() {
        assertThatThrownBy(() -> service.describe(plan.getId(), bridge.getId(), "visitor"))   // private plan of someone else
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.describe(plan.getId(), UUID.randomUUID(), "explorer"))
                .isInstanceOf(NoSuchElementException.class);
    }

    private User saveUser(String username) {
        User u = new User();
        u.setUsername(username);
        u.setEmail(username + "@example.com");
        u.setPasswordHash("{noop}unused");
        return userRepository.save(u);
    }
}
