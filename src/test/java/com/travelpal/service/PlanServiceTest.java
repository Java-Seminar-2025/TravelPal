package com.travelpal.service;

import com.travelpal.entity.Plan;
import com.travelpal.entity.PlanItem;
import com.travelpal.entity.User;
import com.travelpal.repository.PlanRepository;
import com.travelpal.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
class PlanServiceTest {

    @Autowired
    private PlanService planService;

    @Autowired
    private PlanRepository planRepository;

    @Autowired
    private UserRepository userRepository;

    private Plan plan;
    private PlanItem firstItem;
    private PlanItem secondItem;

    @BeforeEach
    void setUp() {
        User owner = new User();
        owner.setUsername("planner");
        owner.setEmail("planner@example.com");
        owner.setPasswordHash("{noop}unused");
        owner.setRole(User.Role.USER);
        userRepository.save(owner);

        User other = new User();
        other.setUsername("stranger");
        other.setEmail("stranger@example.com");
        other.setPasswordHash("{noop}unused");
        other.setRole(User.Role.USER);
        userRepository.save(other);

        Plan p = new Plan();
        p.setOwner(owner);
        p.setTitle("Omiš Trip");
        p.setCity("Omiš");
        p.setDays(3);
        p.setVisibility(Plan.Visibility.PRIVATE);

        firstItem = createItem(p, "Mirabela Fortress", 1, 1);
        secondItem = createItem(p, "Cetina Canyon", 1, 2);
        p.getPlanItems().addAll(List.of(firstItem, secondItem));

        plan = planRepository.saveAndFlush(p);
    }

    @Test
    void reorderItemsUpdatesDayAndOrderIndex() {
        List<PlanService.ReorderItemRequest> updates = List.of(
                new PlanService.ReorderItemRequest(secondItem.getId(), 2, 1),
                new PlanService.ReorderItemRequest(firstItem.getId(), 2, 2)
        );

        planService.reorderItems(plan.getId(), updates, "planner");

        Plan updated = planRepository.findWithDetailsById(plan.getId()).orElseThrow();
        Map<UUID, PlanItem> byId = updated.getPlanItems().stream()
                .collect(Collectors.toMap(PlanItem::getId, i -> i));

        assertThat(byId.get(secondItem.getId()).getDayNumber()).isEqualTo(2);
        assertThat(byId.get(secondItem.getId()).getOrderIndex()).isEqualTo(1);
        assertThat(byId.get(firstItem.getId()).getDayNumber()).isEqualTo(2);
        assertThat(byId.get(firstItem.getId()).getOrderIndex()).isEqualTo(2);
    }

    @Test
    void reorderItemsRejectsInvalidDayAndNonOwner() {
        List<PlanService.ReorderItemRequest> outOfRange = List.of(
                new PlanService.ReorderItemRequest(firstItem.getId(), 5, 1)
        );
        assertThatThrownBy(() -> planService.reorderItems(plan.getId(), outOfRange, "planner"))
                .isInstanceOf(IllegalArgumentException.class);

        List<PlanService.ReorderItemRequest> valid = List.of(
                new PlanService.ReorderItemRequest(firstItem.getId(), 1, 2),
                new PlanService.ReorderItemRequest(secondItem.getId(), 1, 1)
        );
        assertThatThrownBy(() -> planService.reorderItems(plan.getId(), valid, "stranger"))
                .isInstanceOf(AccessDeniedException.class);

        List<PlanService.ReorderItemRequest> unknownItem = List.of(
                new PlanService.ReorderItemRequest(UUID.randomUUID(), 1, 1)
        );
        assertThatThrownBy(() -> planService.reorderItems(plan.getId(), unknownItem, "planner"))
                .isInstanceOf(NoSuchElementException.class);
    }

    private PlanItem createItem(Plan targetPlan, String name, int day, int order) {
        PlanItem item = new PlanItem();
        item.setPlan(targetPlan);
        item.setName(name);
        item.setLatitude(43.4447);
        item.setLongitude(16.6886);
        item.setDayNumber(day);
        item.setOrderIndex(order);
        return item;
    }
}