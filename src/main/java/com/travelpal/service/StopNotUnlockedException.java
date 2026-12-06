package com.travelpal.service;

/** A check-in at a stop of a later day than the one the user is on (turned into HTTP 409 by WebExceptionHandler). */
public class StopNotUnlockedException extends RuntimeException {

    public StopNotUnlockedException(int stopDay, int currentDay) {
        super("This stop is planned for day " + stopDay + " and you are on day " + currentDay
                + ". Start the next day early to visit it today.");
    }
}
