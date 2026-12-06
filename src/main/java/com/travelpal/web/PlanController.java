package com.travelpal.web;

import com.travelpal.entity.Plan;
import com.travelpal.entity.PlanItem;
import com.travelpal.service.AdventureService;
import com.travelpal.service.GamificationService;
import com.travelpal.service.PlanService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Plan pages. The logged-in user always comes from {@link Principal} (the login session),
 * never from the form, so nobody can act as another user. Permission checks live in PlanService.
 */
@Controller
@RequestMapping("/plans")
@RequiredArgsConstructor
public class PlanController {

    private final PlanService planService;
    private final AdventureService adventureService;
    private final GamificationService gamificationService;

    /** Shows the "Demo location" button on plan maps (for testing and presentations). */
    @Value("${travelpal.demo-location.enabled:true}")
    private boolean demoLocationEnabled;

    @GetMapping
    public String listPlans(@RequestParam(required = false) String city,
                            Principal principal,
                            Model model) {
        model.addAttribute("publicPlans", planService.getPublicPlans(city));
        model.addAttribute("myPlans", planService.getMyPlans(principal.getName()));
        model.addAttribute("cityFilter", city != null ? city : "");
        model.addAttribute("levelProgress", gamificationService.getProgressForUsername(principal.getName()));
        return "plans/list";
    }

    @GetMapping("/new")
    public String newPlanForm(Model model) {
        model.addAttribute("planForm", new PlanForm());
        return "plans/form";
    }

    @PostMapping
    public String createPlan(@Valid @ModelAttribute("planForm") PlanForm form,
                             BindingResult bindingResult,
                             Principal principal,
                             RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return "plans/form";
        }
        Plan created = planService.createPlan(form, principal.getName());
        redirectAttributes.addFlashAttribute("message", "Plan created. Now add the places you want to visit.");
        return "redirect:/plans/" + created.getId() + "/edit/places";
    }

    /** Viewing (and playing) a plan: map, stops, walking routes, my location and check-ins. No editing here. */
    @GetMapping("/{id}")
    public String planDetail(@PathVariable UUID id, Principal principal, Model model) {
        return showDetail(planService.getPlanDetail(id, principal.getName()), principal, model);
    }

    /**
     * Editing a plan, step 2 of 2: the places. Attractions on the map, add / remove / reorder stops.
     * (Step 1 is /plans/{id}/edit: title, city, days, visibility.)
     */
    @GetMapping("/{id}/edit/places")
    public String editPlaces(@PathVariable UUID id, Principal principal, Model model) {
        Plan plan = planService.getPlanForEditing(id, principal.getName());
        PlanItemForm itemForm = new PlanItemForm();
        itemForm.setDayNumber(1);
        itemForm.setOrderIndex(nextOrderByDay(plan).getOrDefault(1, 1));
        model.addAttribute("itemForm", itemForm);
        return showPlacesEditor(plan, model);
    }

    @GetMapping("/{id}/edit")
    public String editPlanForm(@PathVariable UUID id, Principal principal, Model model) {
        model.addAttribute("planForm", planService.getEditForm(id, principal.getName()));
        model.addAttribute("planId", id);
        return "plans/form";
    }

    @PostMapping("/{id}/edit")
    public String updatePlan(@PathVariable UUID id,
                             @Valid @ModelAttribute("planForm") PlanForm form,
                             BindingResult bindingResult,
                             Principal principal,
                             Model model,
                             RedirectAttributes redirectAttributes) {
        model.addAttribute("planId", id);
        if (bindingResult.hasErrors()) {
            return "plans/form";
        }
        try {
            planService.updatePlan(id, form, principal.getName());
        } catch (IllegalArgumentException ex) {
            bindingResult.rejectValue("days", "tooShort", ex.getMessage());
            return "plans/form";
        }
        redirectAttributes.addFlashAttribute("message", "Details saved. Now the places.");
        return "redirect:/plans/" + id + "/edit/places";
    }

    @PostMapping("/{id}/items")
    public String addItem(@PathVariable UUID id,
                          @Valid @ModelAttribute("itemForm") PlanItemForm form,
                          BindingResult bindingResult,
                          Principal principal,
                          Model model,
                          RedirectAttributes redirectAttributes) {
        if (!bindingResult.hasErrors()) {
            try {
                planService.addItem(id, form, principal.getName());
                redirectAttributes.addFlashAttribute("message", "Added " + form.getName().trim() + " to day " + form.getDayNumber() + ".");
                return "redirect:/plans/" + id + "/edit/places";
            } catch (IllegalArgumentException ex) {
                bindingResult.rejectValue("dayNumber", "invalidDay", ex.getMessage());
            }
        }
        return showPlacesEditor(planService.getPlanForEditing(id, principal.getName()), model);
    }

    @PostMapping("/{id}/items/{itemId}/delete")
    public String removeItem(@PathVariable UUID id, @PathVariable UUID itemId,
                             Principal principal, RedirectAttributes redirectAttributes) {
        planService.removeItem(id, itemId, principal.getName());
        redirectAttributes.addFlashAttribute("message", "Place removed.");
        return "redirect:/plans/" + id + "/edit/places";
    }

    @PostMapping("/{id}/copy")
    public String copyPlan(@PathVariable UUID id, Principal principal, RedirectAttributes redirectAttributes) {
        Plan copied = planService.copyPublicPlan(id, principal.getName());
        redirectAttributes.addFlashAttribute("message", "Plan copied to your plans.");
        return "redirect:/plans/" + copied.getId();
    }

    @PostMapping("/{id}/delete")
    public String deletePlan(@PathVariable UUID id, Principal principal, RedirectAttributes redirectAttributes) {
        planService.deletePlan(id, principal.getName());
        redirectAttributes.addFlashAttribute("message", "Plan deleted.");
        return "redirect:/plans";
    }

    private String showDetail(Plan plan, Principal principal, Model model) {
        model.addAttribute("plan", plan);
        model.addAttribute("canModify", planService.canModify(plan, principal.getName()));   // Edit / Delete buttons
        model.addAttribute("itemsByDay", itemsByDay(plan));
        model.addAttribute("demoLocation", demoLocationEnabled);
        model.addAttribute("progress", adventureService.getProgress(plan, LocalDate.now(), principal.getName()));   // my visited stops and day (the page then refreshes it with the browser's own date)
        return "plans/detail";
    }

    private String showPlacesEditor(Plan plan, Model model) {
        model.addAttribute("plan", plan);
        model.addAttribute("itemsByDay", itemsByDay(plan));
        model.addAttribute("nextOrderByDay", nextOrderByDay(plan));
        return "plans/places";
    }

    /** Day number -> that day's stops (in order), with an empty list for days that have no stops yet. */
    private Map<Integer, List<PlanItem>> itemsByDay(Plan plan) {
        Map<Integer, List<PlanItem>> days = new TreeMap<>();
        for (int day = 1; day <= plan.getDays(); day++) {
            days.put(day, new ArrayList<>());
        }
        plan.getPlanItems().forEach(item -> days.computeIfAbsent(item.getDayNumber(), d -> new ArrayList<>()).add(item));
        return days;
    }

    private Map<Integer, Integer> nextOrderByDay(Plan plan) {
        Map<Integer, Integer> nextOrder = new TreeMap<>();
        for (int day = 1; day <= plan.getDays(); day++) {
            final int targetDay = day;
            int maxOrder = plan.getPlanItems().stream()
                    .filter(item -> item.getDayNumber() == targetDay)
                    .mapToInt(PlanItem::getOrderIndex)
                    .max()
                    .orElse(0);
            nextOrder.put(targetDay, maxOrder + 1);
        }
        return nextOrder;
    }

    @PostMapping("/{id}/items/reorder")
    @ResponseBody
    public ResponseEntity<Void> reorderItems(@PathVariable UUID id,
                                             @RequestBody List<PlanService.ReorderItemRequest> updates,
                                             Principal principal) {
        planService.reorderItems(id, updates, principal.getName());
        return ResponseEntity.ok().build();
    }
}
