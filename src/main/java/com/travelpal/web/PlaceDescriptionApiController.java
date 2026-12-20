package com.travelpal.web;

import com.travelpal.dto.PlaceDescription;
import com.travelpal.dto.PlacePhoto;
import com.travelpal.service.PlaceDescriptionService;
import com.travelpal.service.PlacePhotoService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

/**
 * JSON API for the info about a plan's stop: the AI "what you are looking at" text and a few photos.
 * Anyone who can view the plan may read them. The first description request for a stop asks Gemini (a few seconds);
 * after that the saved text comes back immediately.
 */
@RestController
@RequestMapping("/api/plans/{planId}/items/{itemId}")
@RequiredArgsConstructor
public class PlaceDescriptionApiController {

    private final PlaceDescriptionService placeDescriptionService;
    private final PlacePhotoService placePhotoService;

    /** GET /api/plans/{planId}/items/{itemId}/description -> 403 not your private plan, 404 no such stop, 503 AI down */
    @GetMapping("/description")
    public PlaceDescription description(@PathVariable UUID planId, @PathVariable UUID itemId, Principal principal) {
        return placeDescriptionService.describe(planId, itemId, principal.getName());
    }

    /** GET /api/plans/{planId}/items/{itemId}/photos -> up to 6 photos (empty list if none); 403 / 404 as above, 503 Commons down */
    @GetMapping("/photos")
    public List<PlacePhoto> photos(@PathVariable UUID planId, @PathVariable UUID itemId, Principal principal) {
        return placePhotoService.photos(planId, itemId, principal.getName());
    }
}
