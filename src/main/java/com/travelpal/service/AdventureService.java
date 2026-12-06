package com.travelpal.service;

import com.travelpal.dto.VisitProgress;
import com.travelpal.entity.Adventure;
import com.travelpal.entity.Plan;
import com.travelpal.entity.PlanItem;
import com.travelpal.entity.User;
import com.travelpal.entity.Visit;
import com.travelpal.repository.AdventureRepository;
import com.travelpal.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

/**
 * "Playing" a plan: the user's adventure on it and the stops they have visited (checked in at).
 *
 * - Progress is per user: everyone who can view a plan (their own, or someone's PUBLIC plan) has their own visits.
 * - The first check-in on a plan starts the user's adventure; it is COMPLETED once every stop is visited.
 * - The server checks the distance itself, so a stop can't be checked in from the other side of the city.
 * - Days: the user is on one day of the plan at a time and can only check in at stops of that day or earlier ones.
 *   Every midnight moves them one day forward; "start next day" does it early (e.g. day 1 finished by lunch).
 *   Midnight is the user's own: their browser sends its local date as {@code today}.
 */
@Service
@RequiredArgsConstructor
public class AdventureService {

    /** A bit more than the 40 m zone shown on the map, to allow for GPS jitter. */
    public static final double CHECK_IN_RADIUS_METERS = 50;

    private final AdventureRepository adventureRepository;
    private final UserRepository userRepository;
    private final PlanService planService;

    @Transactional(readOnly = true)
    public VisitProgress getProgress(UUID planId, LocalDate today, String username) {
        Plan plan = planService.getPlanDetail(planId, username);   // also checks the user may view the plan
        return getProgress(plan, today, username);
    }

    /** Progress for a plan the caller has already loaded (and checked the user may view), e.g. the plan page. */
    @Transactional(readOnly = true)
    public VisitProgress getProgress(Plan plan, LocalDate today, String username) {
        Adventure adventure = currentAdventure(plan, username).orElse(null);
        return progress(plan, adventure, currentDay(plan, adventure, today));
    }

    @Transactional
    public VisitProgress checkIn(UUID planId, UUID itemId, double latitude, double longitude, LocalDate today,
                                 String username) {
        Plan plan = planService.getPlanDetail(planId, username);
        PlanItem item = plan.getPlanItems().stream()
                .filter(i -> i.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Stop " + itemId + " is not part of plan " + planId));
        if (item.getLatitude() == null || item.getLongitude() == null) {
            throw new NoSuchElementException("Stop " + itemId + " has no position on the map");
        }

        Adventure adventure = currentAdventure(plan, username).orElse(null);
        int day = currentDay(plan, adventure, today);
        if (item.getDayNumber() > day) {
            throw new StopNotUnlockedException(item.getDayNumber(), day);
        }

        double meters = distanceMeters(latitude, longitude, item.getLatitude(), item.getLongitude());
        if (meters > CHECK_IN_RADIUS_METERS) {
            throw new TooFarFromStopException(meters, CHECK_IN_RADIUS_METERS);
        }

        if (adventure == null) {
            adventure = startAdventure(plan, username, today);
        }
        rememberDay(adventure, day, today);
        boolean alreadyVisited = adventure.getVisits().stream().anyMatch(v -> v.getPlanItem().getId().equals(itemId));
        if (!alreadyVisited) {
            Visit visit = new Visit();
            visit.setAdventure(adventure);
            visit.setPlanItem(item);
            adventure.getVisits().add(visit);   // saved through the adventure (cascade), and deleted with it on reset
        }

        VisitProgress progress = progress(plan, adventure, day);
        adventure.setStatus(progress.completed() ? Adventure.Status.COMPLETED : Adventure.Status.ACTIVE);
        return progress;
    }

    /**
     * "Continue with the next day today": unlocks the next day's stops now (e.g. day 1 is done early).
     * The next midnight still moves one day forward, so after merging day 2 into today, tomorrow is day 3.
     */
    @Transactional
    public VisitProgress startNextDay(UUID planId, LocalDate today, String username) {
        Plan plan = planService.getPlanDetail(planId, username);
        Adventure adventure = currentAdventure(plan, username).orElseGet(() -> startAdventure(plan, username, today));
        int day = currentDay(plan, adventure, today);
        if (day >= plan.getDays()) {
            throw new LastDayReachedException();
        }
        rememberDay(adventure, day + 1, today);
        return progress(plan, adventure, day + 1);
    }

    /** Forget the user's visits on this plan and go back to day 1 (e.g. to play it again or to repeat a demo). */
    @Transactional
    public VisitProgress resetProgress(UUID planId, String username) {
        Plan plan = planService.getPlanDetail(planId, username);
        adventureRepository.deleteAll(adventureRepository.findByUserIdAndPlanId(getUser(username).getId(), planId));
        return progress(plan, null, 1);
    }

    // --- helpers ---

    /**
     * The day of the plan the user is on: the stored day plus one for every midnight since it was stored,
     * never past the plan's last day. Without an adventure (nothing visited yet) it is day 1.
     */
    static int currentDay(Plan plan, Adventure adventure, LocalDate today) {
        if (adventure == null) {
            return 1;
        }
        long midnightsPassed = Math.max(0, ChronoUnit.DAYS.between(adventure.getDayStartedOn(), today));
        return (int) Math.min(plan.getDays(), adventure.getCurrentDay() + midnightsPassed);
    }

    private void rememberDay(Adventure adventure, int day, LocalDate today) {
        adventure.setCurrentDay(day);
        adventure.setDayStartedOn(today);
    }

    private VisitProgress progress(Plan plan, Adventure adventure, int currentDay) {
        List<UUID> visited = adventure == null ? List.of()
                : adventure.getVisits().stream().map(v -> v.getPlanItem().getId()).toList();
        int total = plan.getPlanItems().size();
        return new VisitProgress(visited, visited.size(), total, total > 0 && visited.size() >= total,
                currentDay, plan.getDays());
    }

    private Optional<Adventure> currentAdventure(Plan plan, String username) {
        return adventureRepository.findFirstByUserIdAndPlanIdOrderByStartedAtDesc(getUser(username).getId(), plan.getId());
    }

    private Adventure startAdventure(Plan plan, String username, LocalDate today) {
        Adventure adventure = new Adventure();
        adventure.setUser(getUser(username));
        adventure.setPlan(plan);
        adventure.setDayStartedOn(today);
        return adventureRepository.save(adventure);
    }

    private User getUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new NoSuchElementException("User not found: " + username));
    }

    /** Distance between two points on Earth in meters (haversine formula). */
    static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double earthRadius = 6_371_000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return earthRadius * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}
