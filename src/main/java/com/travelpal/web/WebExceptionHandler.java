package com.travelpal.web;

import com.travelpal.service.AiUnavailableException;
import com.travelpal.service.LastDayReachedException;
import com.travelpal.service.PhotosUnavailableException;
import com.travelpal.service.StopNotUnlockedException;
import com.travelpal.service.TooFarFromStopException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.io.IOException;
import java.util.NoSuchElementException;

/**
 * Turns "not found" errors from the services (e.g. a plan id that doesn't exist) into a 404 page
 * instead of a 500 server error. "Not allowed" (AccessDeniedException) is already turned into 403 by Spring Security.
 */
@ControllerAdvice
public class WebExceptionHandler {

    @ExceptionHandler(NoSuchElementException.class)
    public void notFound(HttpServletResponse response) throws IOException {
        response.sendError(HttpServletResponse.SC_NOT_FOUND);
    }

    /** A check-in at a stop of a later day, or "next day" on the last day: 409 "Conflict". */
    @ExceptionHandler({StopNotUnlockedException.class, LastDayReachedException.class})
    public void conflict(RuntimeException e, HttpServletResponse response) throws IOException {
        response.sendError(HttpServletResponse.SC_CONFLICT, e.getMessage());
    }

    /** Gemini can't write a description right now: 503 "Service Unavailable" (the page then says "try again later"). */
    @ExceptionHandler(AiUnavailableException.class)
    public void aiUnavailable(HttpServletResponse response) throws IOException {
        response.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "The AI description is not available right now");
    }

    /** Wikimedia Commons is down or busy: 503, the page offers "Try again". */
    @ExceptionHandler(PhotosUnavailableException.class)
    public void photosUnavailable(HttpServletResponse response) throws IOException {
        response.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "Photos are not available right now");
    }

    /** A check-in from too far away: 422 "Unprocessable Content", with the distance in the message. */
    @ExceptionHandler(TooFarFromStopException.class)
    public void tooFar(TooFarFromStopException e, HttpServletResponse response) throws IOException {
        response.sendError(422, e.getMessage());
    }
}
