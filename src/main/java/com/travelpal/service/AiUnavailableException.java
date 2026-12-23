package com.travelpal.service;

/** Gemini could not be reached or gave no usable answer (the API turns this into HTTP 503). */
public class AiUnavailableException extends RuntimeException {

    public AiUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
