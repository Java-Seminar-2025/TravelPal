package com.travelpal.service;

/** A check-in was sent from too far away from the stop (turned into HTTP 422 by WebExceptionHandler). */
public class TooFarFromStopException extends RuntimeException {

    public TooFarFromStopException(double meters, double allowedMeters) {
        super("You are " + Math.round(meters) + " m from this stop; check-in works within " + Math.round(allowedMeters) + " m");
    }
}
