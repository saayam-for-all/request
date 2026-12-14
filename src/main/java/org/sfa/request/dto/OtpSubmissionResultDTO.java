package org.sfa.request.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.sfa.request.model.enums.OtpSubmissionOutcome;

/**
 * Response of the verification API for one code submission (Part 3, issue #95).
 * Never contains codes or hashes.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OtpSubmissionResultDTO {

    private String requestId;

    private OtpSubmissionOutcome outcome;

    /** User-facing explanation of {@code outcome}. */
    private String message;

    /**
     * Attempts left for the code the submitter enters, when relevant
     * (INCORRECT, EXHAUSTED, CORRECT_WAITING_FOR_OTHER, ALREADY_CONFIRMED); otherwise null.
     */
    private Integer attemptsRemaining;

    /** True once both codes are confirmed. */
    private boolean bothVerified;
}
