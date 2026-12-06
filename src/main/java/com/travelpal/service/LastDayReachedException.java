package com.travelpal.service;

/** "Start the next day" while already on the plan's last day (turned into HTTP 409 by WebExceptionHandler). */
public class LastDayReachedException extends RuntimeException {

    public LastDayReachedException() {
        super("You are already on the last day of this plan");
    }
}
