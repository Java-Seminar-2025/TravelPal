package com.travelpal.dto;

import java.util.List;
import java.util.UUID;

/**
 * The logged-in user's progress on one plan.
 *
 * @param visitedItemIds ids of the plan's stops the user has checked in at
 * @param completed      true when every stop of the plan has been visited
 */
public record VisitProgress(List<UUID> visitedItemIds, int visitedCount, int totalCount, boolean completed) {
}
