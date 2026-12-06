package com.travelpal.web;

import com.travelpal.service.GamificationService;
import com.travelpal.service.PlanService;
import com.travelpal.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.security.Principal;

@Controller
@RequiredArgsConstructor
public class ProfileController {

    private final UserService userService;
    private final GamificationService gamificationService;
    private final PlanService planService;

    @GetMapping("/profile")
    public String profile(Principal principal, Model model) {
        String username = principal.getName();
        model.addAttribute("user", userService.getRequiredUser(username));
        model.addAttribute("levelProgress", gamificationService.getProgressForUsername(username));
        model.addAttribute("plansCount", planService.getMyPlans(username).size());
        model.addAttribute("badges", gamificationService.getBadgesForUsername(username));
        return "profile";
    }
}