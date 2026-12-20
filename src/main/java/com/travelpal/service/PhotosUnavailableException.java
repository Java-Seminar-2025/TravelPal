package com.travelpal.service;

/** Wikimedia Commons can't be reached or is too busy, so we don't know if there are photos (the page offers "Try again"). */
public class PhotosUnavailableException extends RuntimeException {

    public PhotosUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
