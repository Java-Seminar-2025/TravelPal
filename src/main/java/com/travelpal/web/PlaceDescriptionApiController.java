package com.travelpal.web;

import com.travelpal.dto.PlaceDescription;
import com.travelpal.service.PlaceDescriptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

/**
 * JSON API for the AI "what you are looking at" text of a plan's stop (shown when you arrive there).
 * Anyone who can view the plan may read it. The first request for a stop asks Gemini (a few seconds);
 * after that the saved text comes back immediately.
 */
@RestController
@RequestMapping("/api/plans/{planId}/items/{itemId}")
@RequiredArgsConstructor
public class PlaceDescriptionApiController {

    private final PlaceDescriptionService placeDescriptionService;

    /** GET /api/plans/{planId}/items/{itemId}/description -> 403 not your private plan, 404 no such stop, 503 AI down */
    @GetMapping("/description")
    public PlaceDescription description(@PathVariable UUID planId, @PathVariable UUID itemId, Principal principal) {
        return placeDescriptionService.describe(planId, itemId, principal.getName());
    }
}
