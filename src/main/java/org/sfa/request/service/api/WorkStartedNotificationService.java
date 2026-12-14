package org.sfa.request.service.api;

import org.sfa.request.dto.WorkStartedNotificationResultDTO;

/**
 * Step S6 of Part 3 (OTP verification, issue #95): after both codes are confirmed,
 * tell the requester and the lead volunteer that work on the request has started.
 */
public interface WorkStartedNotificationService {

    /**
     * Sends the "Work Started" notification to both parties by SMS and/or email.
     *
     * <p>Best effort: a party with no contact details, or with one failed channel, does not
     * fail the step. It fails only if sends were attempted and every one of them errored.</p>
     *
     * @throws IllegalArgumentException if a required field is missing
     * @throws org.sfa.request.exception.types.WorkStartedNotificationFailedException
     *         if every attempted send failed (retryable)
     */
    WorkStartedNotificationResultDTO notifyWorkStarted(String requestId, String requesterId, String leadVolunteerId);
}
