package org.sfa.request.service.api;

import org.sfa.request.dto.OtpSubmissionResultDTO;

/**
 * Steps S3–S5 of Part 3 (OTP verification, issue #95): check a code submitted by one
 * of the two parties, and resume the paused workflow once there is a final result.
 */
public interface OtpVerificationService {

    /**
     * Checks a code submitted by {@code userId} for {@code requestId}.
     *
     * <p>The requester submits the code the lead volunteer read to them, and vice versa.
     * The workflow is resumed exactly once: with {@code {"result": "VERIFIED"}} when both
     * codes are confirmed, or {@code {"result": "EXHAUSTED"}} when a code runs out of
     * attempts. Wrong attempts with attempts left do not resume it.</p>
     *
     * <p>{@code userId} is trusted as sent by the caller, like the existing request APIs.</p>
     *
     * @throws IllegalArgumentException if {@code requestId} or {@code userId} is blank
     */
    OtpSubmissionResultDTO submit(String requestId, String userId, String code);
}
