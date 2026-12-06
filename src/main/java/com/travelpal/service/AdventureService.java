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
    public VisitProgress getProgress(UUID planId, String username) {
        Plan plan = planService.getPlanDetail(planId, username);   // also checks the user may view the plan
        return progress(plan, currentAdventure(plan, username).orElse(null));
    }

    /** Progress for a plan the caller has already loaded (and checked the user may view), e.g. the plan page. */
    @Transactional(readOnly = true)
    public VisitProgress getProgress(Plan plan, String username) {
        return progress(plan, currentAdventure(plan, username).orElse(null));
    }

    @Transactional
    public VisitProgress checkIn(UUID planId, UUID itemId, double latitude, double longitude, String username) {
        Plan plan = planService.getPlanDetail(planId, username);
        PlanItem item = plan.getPlanItems().stream()
                .filter(i -> i.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Stop " + itemId + " is not part of plan " + planId));
        if (item.getLatitude() == null || item.getLongitude() == null) {
            throw new NoSuchElementException("Stop " + itemId + " has no position on the map");
        }

        double meters = distanceMeters(latitude, longitude, item.getLatitude(), item.getLongitude());
        if (meters > CHECK_IN_RADIUS_METERS) {
            throw new TooFarFromStopException(meters, CHECK_IN_RADIUS_METERS);
        }

        Adventure adventure = currentAdventure(plan, username).orElseGet(() -> startAdventure(plan, username));
        boolean alreadyVisited = adventure.getVisits().stream().anyMatch(v -> v.getPlanItem().getId().equals(itemId));
        if (!alreadyVisited) {
            Visit visit = new Visit();
            visit.setAdventure(adventure);
            visit.setPlanItem(item);
            adventure.getVisits().add(visit);   // saved through the adventure (cascade), and deleted with it on reset
        }

        VisitProgress progress = progress(plan, adventure);
        adventure.setStatus(progress.completed() ? Adventure.Status.COMPLETED : Adventure.Status.ACTIVE);
        return progress;
    }

    /** Forget the user's visits on this plan (e.g. to play it again or to repeat a demo). */
    @Transactional
    public VisitProgress resetProgress(UUID planId, String username) {
        Plan plan = planService.getPlanDetail(planId, username);
        adventureRepository.deleteAll(adventureRepository.findByUserIdAndPlanId(getUser(username).getId(), planId));
        return progress(plan, null);
    }

    // --- helpers ---

    private VisitProgress progress(Plan plan, Adventure adventure) {
        List<UUID> visited = adventure == null ? List.of()
                : adventure.getVisits().stream().map(v -> v.getPlanItem().getId()).toList();
        int total = plan.getPlanItems().size();
        return new VisitProgress(visited, visited.size(), total, total > 0 && visited.size() >= total);
    }

    private Optional<Adventure> currentAdventure(Plan plan, String username) {
        return adventureRepository.findFirstByUserIdAndPlanIdOrderByStartedAtDesc(getUser(username).getId(), plan.getId());
    }

    private Adventure startAdventure(Plan plan, String username) {
        Adventure adventure = new Adventure();
        adventure.setUser(getUser(username));
        adventure.setPlan(plan);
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
