package org.sfa.request.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.sfa.request.dto.OtpSubmissionResultDTO;
import org.sfa.request.model.entity.OtpVerification;
import org.sfa.request.model.enums.OtpParty;
import org.sfa.request.model.enums.OtpSubmissionOutcome;
import org.sfa.request.model.enums.OtpVerificationState;
import org.sfa.request.repository.OtpVerificationRepository;
import org.sfa.request.service.api.OtpVerificationService;
import org.sfa.request.service.api.WorkflowCallbackService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Steps S3–S5 of Part 3 (OTP verification, issue #95).
 *
 * <p>Each submission runs in its own transaction against the current PENDING record:</p>
 * <ul>
 *   <li>The requester enters the code sent to the lead volunteer, and vice versa.</li>
 *   <li>Wrong code: that code loses one attempt. At zero the record becomes EXHAUSTED and
 *       the workflow is resumed with {@code {"result": "EXHAUSTED"}}.</li>
 *   <li>Right code: that code is marked verified. When both are, the record becomes
 *       VERIFIED and the workflow is resumed with {@code {"result": "VERIFIED"}}. This is
 *       step S5; the request status is not changed (it stays IN_PROGRESS).</li>
 * </ul>
 *
 * <p><b>Exactly one resume.</b> The record has an optimistic-lock version. If both parties
 * submit at the same moment, one write fails and is retried against the fresh row, so
 * only the submission that actually completes the pair resumes the workflow. The row is
 * flushed before the resume call, and a failed resume rolls the submission back, so the
 * user can simply submit again.</p>
 *
 * <p>Codes are never logged.</p>
 */
@Slf4j
@Service
public class OtpVerificationServiceImpl implements OtpVerificationService {

    /** Attempts to re-run a submission that lost a concurrent-write race. */
    static final int MAX_CONFLICT_RETRIES = 3;

    static final String RESULT_KEY = "result";

    private static final String CODE_PATTERN = "\\d{" + OtpCodeGenerator.CODE_LENGTH + "}";

    private final OtpVerificationRepository otpVerificationRepository;
    private final OtpCodeHasher codeHasher;
    private final WorkflowCallbackService workflowCallbackService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    @Autowired
    public OtpVerificationServiceImpl(OtpVerificationRepository otpVerificationRepository,
                                      OtpCodeHasher codeHasher,
                                      WorkflowCallbackService workflowCallbackService,
                                      PlatformTransactionManager transactionManager) {
        this(otpVerificationRepository, codeHasher, workflowCallbackService,
                new TransactionTemplate(transactionManager), Clock.systemUTC());
    }

    /** Used by tests. */
    OtpVerificationServiceImpl(OtpVerificationRepository otpVerificationRepository,
                               OtpCodeHasher codeHasher,
                               WorkflowCallbackService workflowCallbackService,
                               TransactionTemplate transactionTemplate,
                               Clock clock) {
        this.otpVerificationRepository = otpVerificationRepository;
        this.codeHasher = codeHasher;
        this.workflowCallbackService = workflowCallbackService;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    @Override
    public OtpSubmissionResultDTO submit(String requestId, String userId, String code) {
        if (!StringUtils.hasText(requestId)) {
            throw new IllegalArgumentException("requestId is required");
        }
        if (!StringUtils.hasText(userId)) {
            throw new IllegalArgumentException("userId is required");
        }

        // Tolerate "123 456" or surrounding spaces; anything else is rejected without
        // using an attempt.
        String normalizedCode = code == null ? "" : code.replaceAll("\\s", "");
        if (!normalizedCode.matches(CODE_PATTERN)) {
            return result(requestId, OtpSubmissionOutcome.INVALID_CODE_FORMAT, null, false);
        }

        for (int attempt = 1; ; attempt++) {
            try {
                return transactionTemplate.execute(status -> submitOnce(requestId, userId, normalizedCode));
            } catch (OptimisticLockingFailureException e) {
                if (attempt >= MAX_CONFLICT_RETRIES) {
                    throw e;
                }
                log.info("Concurrent OTP submission on request {}; retrying ({}/{})",
                        requestId, attempt, MAX_CONFLICT_RETRIES);
            }
        }
    }

    private OtpSubmissionResultDTO submitOnce(String requestId, String userId, String code) {
        List<OtpVerification> pending =
                otpVerificationRepository.findByRequestIdAndState(requestId, OtpVerificationState.PENDING.name());
        if (pending.isEmpty()) {
            return result(requestId, OtpSubmissionOutcome.NO_PENDING_VERIFICATION, null, false);
        }
        // At most one PENDING row is expected (unique index); take the newest defensively.
        OtpVerification record = pending.stream()
                .max(Comparator.comparing(OtpVerification::getCreatedAt,
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElseThrow();

        // The submitter enters the code that was sent to the *other* party.
        OtpParty codeOwner;
        if (userId.equals(record.getRequesterId())) {
            codeOwner = OtpParty.LEAD_VOLUNTEER;
        } else if (userId.equals(record.getLeadVolunteerId())) {
            codeOwner = OtpParty.REQUESTER;
        } else {
            log.warn("User {} is not a party to the OTP verification for request {}", userId, requestId);
            return result(requestId, OtpSubmissionOutcome.NOT_A_PARTY, null, false);
        }

        ZonedDateTime now = ZonedDateTime.now(clock);
        if (!now.isBefore(record.getExpiresAt())) {
            // The workflow's wait state times out on its own; just record why.
            record.setState(OtpVerificationState.EXPIRED.name());
            record.setLastUpdateDate(now);
            otpVerificationRepository.saveAndFlush(record);
            return result(requestId, OtpSubmissionOutcome.EXPIRED, null, false);
        }

        if (isVerified(record, codeOwner)) {
            return result(requestId, OtpSubmissionOutcome.ALREADY_CONFIRMED, attemptsRemaining(record, codeOwner), false);
        }

        String storedHash = codeOwner == OtpParty.REQUESTER
                ? record.getRequesterCodeHash()
                : record.getVolunteerCodeHash();

        if (!codeHasher.matches(record.getOtpVerificationId(), codeOwner, code, storedHash)) {
            return handleWrongCode(record, codeOwner, now);
        }
        return handleRightCode(record, codeOwner, now);
    }

    private OtpSubmissionResultDTO handleWrongCode(OtpVerification record, OtpParty codeOwner, ZonedDateTime now) {
        int remaining = Math.max(0, attemptsRemaining(record, codeOwner) - 1);
        setAttemptsRemaining(record, codeOwner, remaining);
        record.setLastUpdateDate(now);

        if (remaining > 0) {
            otpVerificationRepository.saveAndFlush(record);
            log.info("Incorrect OTP for request {} ({} attempt(s) left on the {} code)",
                    record.getRequestId(), remaining, codeOwner);
            return result(record.getRequestId(), OtpSubmissionOutcome.INCORRECT, remaining, false);
        }

        record.setState(OtpVerificationState.EXHAUSTED.name());
        otpVerificationRepository.saveAndFlush(record);
        boolean resumed = resumeWorkflow(record, OtpVerificationState.EXHAUSTED);
        log.info("OTP verification {} for request {} EXHAUSTED on the {} code (workflow resumed: {})",
                record.getOtpVerificationId(), record.getRequestId(), codeOwner, resumed);
        return result(record.getRequestId(), OtpSubmissionOutcome.EXHAUSTED, 0, false);
    }

    private OtpSubmissionResultDTO handleRightCode(OtpVerification record, OtpParty codeOwner, ZonedDateTime now) {
        setVerified(record, codeOwner);
        record.setLastUpdateDate(now);

        if (!(record.isRequesterCodeVerified() && record.isVolunteerCodeVerified())) {
            otpVerificationRepository.saveAndFlush(record);
            return result(record.getRequestId(), OtpSubmissionOutcome.CORRECT_WAITING_FOR_OTHER,
                    attemptsRemaining(record, codeOwner), false);
        }

        record.setState(OtpVerificationState.VERIFIED.name());
        otpVerificationRepository.saveAndFlush(record);

        if (!resumeWorkflow(record, OtpVerificationState.VERIFIED)) {
            // The paused execution is gone (timed out or ended), so it has already moved on
            // without this verification. Record that rather than claiming success.
            record.setState(OtpVerificationState.EXPIRED.name());
            otpVerificationRepository.saveAndFlush(record);
            log.warn("OTP verification {} for request {} completed after its workflow stopped waiting",
                    record.getOtpVerificationId(), record.getRequestId());
            return result(record.getRequestId(), OtpSubmissionOutcome.EXPIRED, null, false);
        }

        log.info("OTP verification {} for request {} VERIFIED", record.getOtpVerificationId(), record.getRequestId());
        return result(record.getRequestId(), OtpSubmissionOutcome.VERIFIED, null, true);
    }

    /**
     * Resumes the paused execution. Returns false if its token is no longer valid; other
     * failures propagate and roll back this submission.
     */
    private boolean resumeWorkflow(OtpVerification record, OtpVerificationState result) {
        return workflowCallbackService.sendSuccess(record.getTaskToken(), Map.of(RESULT_KEY, result.name()));
    }

    private static boolean isVerified(OtpVerification record, OtpParty codeOwner) {
        return codeOwner == OtpParty.REQUESTER ? record.isRequesterCodeVerified() : record.isVolunteerCodeVerified();
    }

    private static void setVerified(OtpVerification record, OtpParty codeOwner) {
        if (codeOwner == OtpParty.REQUESTER) {
            record.setRequesterCodeVerified(true);
        } else {
            record.setVolunteerCodeVerified(true);
        }
    }

    private static int attemptsRemaining(OtpVerification record, OtpParty codeOwner) {
        return codeOwner == OtpParty.REQUESTER
                ? record.getRequesterCodeAttemptsRemaining()
                : record.getVolunteerCodeAttemptsRemaining();
    }

    private static void setAttemptsRemaining(OtpVerification record, OtpParty codeOwner, int value) {
        if (codeOwner == OtpParty.REQUESTER) {
            record.setRequesterCodeAttemptsRemaining(value);
        } else {
            record.setVolunteerCodeAttemptsRemaining(value);
        }
    }

    private static OtpSubmissionResultDTO result(String requestId, OtpSubmissionOutcome outcome,
                                                 Integer attemptsRemaining, boolean bothVerified) {
        return OtpSubmissionResultDTO.builder()
                .requestId(requestId)
                .outcome(outcome)
                .message(outcome.getMessage())
                .attemptsRemaining(attemptsRemaining)
                .bothVerified(bothVerified)
                .build();
    }
}
