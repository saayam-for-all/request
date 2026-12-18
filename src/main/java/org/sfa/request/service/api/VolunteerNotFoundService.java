package org.sfa.request.service.api;

/**
 * Request #94, row 5: what happens when volunteer matching for a request ends with
 * nobody. Called by the matching workflow (Step Functions), not by the create API,
 * because matching runs after the request is saved.
 *
 * <p>Two separate steps, so that the workflow can retry the alert without repeating
 * the status change:
 * <ol>
 *   <li>{@link #markNoMatch}: the status change, in its own transaction.</li>
 *   <li>{@link #alertSteward}: the steward alert. It throws on a delivery failure, so
 *       the workflow's Retry rule sends it again.</li>
 * </ol>
 */
public interface VolunteerNotFoundService {

    enum Outcome {
        /** The request was moved from MATCHING_VOLUNTEER to VOLUNTEER_NOT_FOUND. Alert the steward. */
        MARKED,
        /** Already VOLUNTEER_NOT_FOUND (a retried step whose first attempt committed, or a second execution). Nothing changes; the workflow still alerts, and the idempotency key lets the receiver drop a repeat. */
        ALREADY_MARKED,
        /** The request exists but is no longer waiting (a volunteer accepted, it was cancelled, ...). */
        NOT_WAITING,
        /** No request has this id. */
        REQUEST_NOT_FOUND,
        /**
         * The VOLUNTEER_NOT_FOUND row is missing from request_status. The request keeps its
         * status. Alert the steward anyway, because nobody else will look at it.
         */
        STATUS_ROW_MISSING
    }

    enum AlertResult {
        /** Handed to the steward-alert Lambda. */
        SENT,
        /** The alert Lambda or the steward list is not configured. Logged as an error, not retried. */
        NOT_CONFIGURED,
        /** No request has this id. */
        REQUEST_NOT_FOUND
    }

    /** Moves a request that is still waiting for a volunteer to VOLUNTEER_NOT_FOUND. Sends nothing. */
    Outcome markNoMatch(String requestId);

    /**
     * Tells the stewards that the request needs manual review.
     *
     * @throws RuntimeException if the alert could not be handed over; the workflow retries it
     */
    AlertResult alertSteward(String requestId);
}
