package com.travelpal.web;

import com.travelpal.dto.CheckInRequest;
import com.travelpal.dto.VisitProgress;
import com.travelpal.service.AdventureService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

/**
 * JSON API for visiting the stops of a plan (used by plan-location.js). Always about the logged-in user's own progress.
 * POST/DELETE need the CSRF token, which the page sends from its meta tags.
 */
@RestController
@RequestMapping("/api/plans/{planId}")
@RequiredArgsConstructor
public class AdventureApiController {

    private final AdventureService adventureService;

    /** GET /api/plans/{planId}/progress -> which stops I have visited */
    @GetMapping("/progress")
    public VisitProgress progress(@PathVariable UUID planId, Principal principal) {
        return adventureService.getProgress(planId, principal.getName());
    }

    /** POST /api/plans/{planId}/items/{itemId}/check-in with {"latitude":..,"longitude":..} -> 422 if too far away */
    @PostMapping("/items/{itemId}/check-in")
    public VisitProgress checkIn(@PathVariable UUID planId, @PathVariable UUID itemId,
                                 @Valid @RequestBody CheckInRequest request, Principal principal) {
        return adventureService.checkIn(planId, itemId, request.latitude(), request.longitude(), principal.getName());
    }

    /** DELETE /api/plans/{planId}/progress -> start over */
    @DeleteMapping("/progress")
    public VisitProgress reset(@PathVariable UUID planId, Principal principal) {
        return adventureService.resetProgress(planId, principal.getName());
    }
}
