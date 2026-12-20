package com.travelpal.dto;

/**
 * One photo of a plan's stop, from Wikimedia Commons.
 *
 * @param imageUrl a resized copy (640 px wide) to show on the page
 * @param pageUrl  the photo's page on Commons (full size, author and license); the page links to it
 * @param author   who took it (plain text, may be null)
 * @param license  e.g. "CC BY-SA 4.0" (may be null)
 */
public record PlacePhoto(String imageUrl, String pageUrl, String author, String license) {
}
