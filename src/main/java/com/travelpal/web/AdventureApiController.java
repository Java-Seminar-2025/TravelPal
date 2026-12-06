package com.travelpal.web;

import com.travelpal.dto.CheckInRequest;
import com.travelpal.dto.VisitProgress;
import com.travelpal.service.AdventureService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * JSON API for playing a plan (used by plan-location.js). Always about the logged-in user's own progress.
 * POST/DELETE need the CSRF token, which the page sends from its meta tags.
 * {@code today} is the user's own date (yyyy-MM-dd), so "midnight" is theirs and not the server's; without it the
 * server's date is used.
 */
@RestController
@RequestMapping("/api/plans/{planId}")
@RequiredArgsConstructor
public class AdventureApiController {

    private final AdventureService adventureService;

    /** GET /api/plans/{planId}/progress?today=2026-12-06 -> which stops I have visited and which day I am on */
    @GetMapping("/progress")
    public VisitProgress progress(@PathVariable UUID planId,
                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate today,
                                  Principal principal) {
        return adventureService.getProgress(planId, orServerDate(today), principal.getName());
    }

    /**
     * POST /api/plans/{planId}/items/{itemId}/check-in with {"latitude":..,"longitude":..,"today":"2026-12-06"}
     * -> 422 if too far away, 409 if the stop belongs to a later day
     */
    @PostMapping("/items/{itemId}/check-in")
    public VisitProgress checkIn(@PathVariable UUID planId, @PathVariable UUID itemId,
                                 @Valid @RequestBody CheckInRequest request, Principal principal) {
        return adventureService.checkIn(planId, itemId, request.latitude(), request.longitude(),
                orServerDate(request.today()), principal.getName());
    }

    /** POST /api/plans/{planId}/next-day?today=2026-12-06 -> continue with the next day today (409 on the last day) */
    @PostMapping("/next-day")
    public VisitProgress startNextDay(@PathVariable UUID planId,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate today,
                                      Principal principal) {
        return adventureService.startNextDay(planId, orServerDate(today), principal.getName());
    }

    /** DELETE /api/plans/{planId}/progress -> start over (back to day 1, nothing visited) */
    @DeleteMapping("/progress")
    public VisitProgress reset(@PathVariable UUID planId, Principal principal) {
        return adventureService.resetProgress(planId, principal.getName());
    }

    private static LocalDate orServerDate(LocalDate today) {
        return today != null ? today : LocalDate.now();
    }
}
