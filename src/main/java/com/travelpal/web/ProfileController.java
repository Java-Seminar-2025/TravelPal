package com.travelpal.web;

import com.travelpal.dto.BadgeProgress;
import com.travelpal.entity.Plan;
import com.travelpal.service.GamificationService;
import com.travelpal.service.PlanService;
import com.travelpal.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.security.Principal;
import java.util.List;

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

        List<BadgeProgress> badges = gamificationService.getBadgesForUsername(username);
        long unlockedBadgesCount = badges.stream().filter(BadgeProgress::unlocked).count();

        var plans = planService.getMyPlans(username);
        long distinctCitiesCount = plans.stream()
                .map(Plan::getCity)
                .filter(c -> c != null && !c.isBlank())
                .map(c -> c.trim().toLowerCase())
                .distinct()
                .count();

        model.addAttribute("badges", badges);
        model.addAttribute("unlockedBadgesCount", unlockedBadgesCount);
        model.addAttribute("totalBadgesCount", badges.size());
        model.addAttribute("plansCount", plans.size());
        model.addAttribute("distinctCitiesCount", distinctCitiesCount);
        model.addAttribute("leaderboard", gamificationService.getLeaderboard(username, 10));
        model.addAttribute("activities", gamificationService.getRecentActivities(username, 10));

        return "profile";
    }
}