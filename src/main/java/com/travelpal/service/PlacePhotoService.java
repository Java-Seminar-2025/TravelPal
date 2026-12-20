package com.travelpal.service;

import com.travelpal.dto.PlacePhoto;
import com.travelpal.entity.Plan;
import com.travelpal.entity.PlanItem;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * A few photos of a plan's stop (from Wikimedia Commons), shown next to its AI description.
 * Anyone who can view the plan can see them. Photos aren't saved in the database.
 */
@Service
@RequiredArgsConstructor
public class PlacePhotoService {

    private final PlanService planService;
    private final WikimediaClient wikimedia;

    /**
     * @return up to 6 photos, or an empty list if Commons has none
     * @throws PhotosUnavailableException if Commons can't be reached or is too busy
     * @throws org.springframework.security.access.AccessDeniedException if the user may not view the plan
     * @throws NoSuchElementException if the plan or the stop doesn't exist
     */
    public List<PlacePhoto> photos(UUID planId, UUID itemId, String username) {
        Plan plan = planService.getPlanDetail(planId, username);   // checks the user may view the plan
        PlanItem item = plan.getPlanItems().stream()
                .filter(i -> i.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Stop " + itemId + " is not part of plan " + planId));
        return wikimedia.findPhotos(item.getName(), plan.getCity(), item.getLatitude(), item.getLongitude());
    }
}
