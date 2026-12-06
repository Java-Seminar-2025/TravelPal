package com.travelpal.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/**
 * Where the user is (from GPS or demo location) when the map checks them in at a stop.
 *
 * @param today the user's own date (their midnight decides which day of the plan they are on); optional
 */
public record CheckInRequest(
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
        LocalDate today) {
}
