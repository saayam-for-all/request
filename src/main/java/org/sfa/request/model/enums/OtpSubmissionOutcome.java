package org.sfa.request.model.enums;

import lombok.Getter;

/**
 * Result of one code submission to the verification API (Part 3, issue #95).
 *
 * <p>Every submission that was actually checked returns HTTP 200, and the client reads
 * {@code outcome}. Non-200 statuses are for requests that could not be checked at all.</p>
 */
@Getter
public enum OtpSubmissionOutcome {

    /** Both codes are now confirmed. The workflow has been resumed. */
    VERIFIED(200, "Both codes are confirmed. You can start."),

    /** The submitter's code was right; the other person has not confirmed theirs yet. */
    CORRECT_WAITING_FOR_OTHER(200, "Code confirmed. Waiting for the other person to enter your code."),

    /** The submitter already confirmed this code. No attempt was used. */
    ALREADY_CONFIRMED(200, "You have already confirmed this code."),

    /** Wrong code. One attempt was used; attempts remain. */
    INCORRECT(200, "That code is incorrect. Please check with the other person and try again."),

    /** Wrong code and no attempts left. The workflow has been resumed towards reassignment. */
    EXHAUSTED(200, "Too many incorrect attempts. The request will be reviewed for reassignment."),

    /** Not a 6-digit code. No attempt was used. */
    INVALID_CODE_FORMAT(400, "Enter the 6-digit code the other person read to you."),

    /** The user is neither the requester nor the lead volunteer on this verification. */
    NOT_A_PARTY(403, "You are not part of this verification."),

    /** No verification is waiting for this request. */
    NO_PENDING_VERIFICATION(404, "There is no verification waiting for this request."),

    /** The codes have expired. */
    EXPIRED(410, "This code has expired.");

    private final int httpStatus;
    private final String message;

    OtpSubmissionOutcome(int httpStatus, String message) {
        this.httpStatus = httpStatus;
        this.message = message;
    }
}
