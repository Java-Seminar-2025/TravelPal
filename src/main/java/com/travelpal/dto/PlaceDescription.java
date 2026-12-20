package com.travelpal.dto;

import java.util.UUID;

/**
 * The "what you are looking at" text for one stop of a plan.
 *
 * @param model which model wrote it, e.g. "gemini-3.5-flash-lite"
 * @param demo  true when it is only a placeholder because Gemini is not set up (no API key / mock mode)
 */
public record PlaceDescription(UUID itemId, String placeName, String description, String model, boolean demo) {
}
