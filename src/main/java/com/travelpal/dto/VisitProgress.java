package com.travelpal.dto;

import java.util.List;
import java.util.UUID;

/**
 * The logged-in user's progress on one plan.
 *
 * @param visitedItemIds ids of the plan's stops the user has checked in at
 * @param completed      true when every stop of the plan has been visited
 * @param currentDay     the plan day the user is on: stops of later days can't be checked in yet
 * @param totalDays      how many days the plan has
 */
public record VisitProgress(List<UUID> visitedItemIds, int visitedCount, int totalCount, boolean completed,
                            int currentDay, int totalDays) {
}
