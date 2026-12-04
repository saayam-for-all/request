package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.sfa.request.dto.OtpSubmissionResultDTO;
import org.sfa.request.model.entity.OtpVerification;
import org.sfa.request.model.enums.OtpParty;
import org.sfa.request.model.enums.OtpSubmissionOutcome;
import org.sfa.request.model.enums.OtpVerificationState;
import org.sfa.request.repository.OtpVerificationRepository;
import org.sfa.request.service.api.WorkflowCallbackService;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class OtpVerificationServiceImplTest {

    private static final String REQUEST_ID = "REQ-1";
    private static final String REQUESTER_ID = "SID-REQUESTER";
    private static final String LEAD_ID = "SID-LEAD";
    private static final String RECORD_ID = "OTP-1";
    private static final String TOKEN = "token-1";
    /** Sent to the requester; the lead volunteer enters it. */
    private static final String REQUESTER_CODE = "111111";
    /** Sent to the lead volunteer; the requester enters it. */
    private static final String VOLUNTEER_CODE = "222222";
    private static final Instant NOW = Instant.parse("2026-11-18T12:00:00Z");

    private final OtpVerificationRepository repository = mock(OtpVerificationRepository.class);
    private final WorkflowCallbackService callback = mock(WorkflowCallbackService.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    private final OtpCodeHasher hasher = new OtpCodeHasher("test-secret");
    private final OtpVerificationServiceImpl service = new OtpVerificationServiceImpl(
            repository, hasher, callback, new TransactionTemplate(txManager), Clock.fixed(NOW, ZoneOffset.UTC));

    OtpVerificationServiceImplTest() {
        when(txManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(callback.sendSuccess(anyString(), anyMap())).thenReturn(true);
    }

    @Test
    void firstCorrectCodeWaitsForTheOtherPerson() {
        OtpVerification record = givenPending(pending());

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, REQUESTER_ID, VOLUNTEER_CODE);

        assertEquals(OtpSubmissionOutcome.CORRECT_WAITING_FOR_OTHER, result.getOutcome());
        assertFalse(result.isBothVerified());
        assertTrue(record.isVolunteerCodeVerified());
        assertFalse(record.isRequesterCodeVerified());
        assertEquals(OtpVerificationState.PENDING.name(), record.getState());
        verify(repository).saveAndFlush(record);
        verifyNoInteractions(callback);
    }

    @Test
    void secondCorrectCodeVerifiesAndResumesTheWorkflowOnce() {
        OtpVerification record = pending();
        record.setVolunteerCodeVerified(true); // requester already confirmed
        givenPending(record);

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, LEAD_ID, REQUESTER_CODE);

        assertEquals(OtpSubmissionOutcome.VERIFIED, result.getOutcome());
        assertTrue(result.isBothVerified());
        assertEquals(OtpVerificationState.VERIFIED.name(), record.getState());
        verify(callback, times(1)).sendSuccess(TOKEN, Map.of("result", "VERIFIED"));
    }

    @Test
    void wrongCodeUsesOneAttemptOfThatCodeOnly() {
        OtpVerification record = givenPending(pending());

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, REQUESTER_ID, "999999");

        assertEquals(OtpSubmissionOutcome.INCORRECT, result.getOutcome());
        assertEquals(2, result.getAttemptsRemaining());
        assertEquals(2, record.getVolunteerCodeAttemptsRemaining());
        assertEquals(3, record.getRequesterCodeAttemptsRemaining(), "the other code's attempts are untouched");
        assertEquals(OtpVerificationState.PENDING.name(), record.getState());
        verify(repository).saveAndFlush(record);
        verifyNoInteractions(callback);
    }

    @Test
    void enteringYourOwnCodeIsWrong() {
        givenPending(pending());

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, REQUESTER_ID, REQUESTER_CODE);

        assertEquals(OtpSubmissionOutcome.INCORRECT, result.getOutcome());
    }

    @Test
    void lastWrongAttemptExhaustsAndResumesTheWorkflow() {
        OtpVerification record = pending();
        record.setRequesterCodeAttemptsRemaining(1);
        givenPending(record);

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, LEAD_ID, "999999");

        assertEquals(OtpSubmissionOutcome.EXHAUSTED, result.getOutcome());
        assertEquals(0, result.getAttemptsRemaining());
        assertEquals(OtpVerificationState.EXHAUSTED.name(), record.getState());
        verify(callback).sendSuccess(TOKEN, Map.of("result", "EXHAUSTED"));
    }

    @Test
    void alreadyConfirmedCodeDoesNotUseAnAttempt() {
        OtpVerification record = pending();
        record.setVolunteerCodeVerified(true);
        givenPending(record);

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, REQUESTER_ID, "999999");

        assertEquals(OtpSubmissionOutcome.ALREADY_CONFIRMED, result.getOutcome());
        assertEquals(3, record.getVolunteerCodeAttemptsRemaining());
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(callback);
    }

    @Test
    void someoneElseIsNotAParty() {
        givenPending(pending());

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, "SID-STRANGER", VOLUNTEER_CODE);

        assertEquals(OtpSubmissionOutcome.NOT_A_PARTY, result.getOutcome());
        assertEquals(403, result.getOutcome().getHttpStatus());
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(callback);
    }

    @Test
    void nothingPending() {
        when(repository.findByRequestIdAndState(REQUEST_ID, "PENDING")).thenReturn(List.of());

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, REQUESTER_ID, VOLUNTEER_CODE);

        assertEquals(OtpSubmissionOutcome.NO_PENDING_VERIFICATION, result.getOutcome());
        assertEquals(404, result.getOutcome().getHttpStatus());
    }

    @Test
    void expiredCodesAreRecordedAndNotChecked() {
        OtpVerification record = pending();
        record.setExpiresAt(ZonedDateTime.ofInstant(NOW, ZoneOffset.UTC)); // expiry is exclusive
        givenPending(record);

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, REQUESTER_ID, VOLUNTEER_CODE);

        assertEquals(OtpSubmissionOutcome.EXPIRED, result.getOutcome());
        assertEquals(OtpVerificationState.EXPIRED.name(), record.getState());
        assertFalse(record.isVolunteerCodeVerified());
        verifyNoInteractions(callback);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"12345", "1234567", "abcdef", "12-456"})
    void badlyFormattedCodesAreRejectedWithoutUsingAnAttempt(String code) {
        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, REQUESTER_ID, code);

        assertEquals(OtpSubmissionOutcome.INVALID_CODE_FORMAT, result.getOutcome());
        assertEquals(400, result.getOutcome().getHttpStatus());
        verifyNoInteractions(repository, callback);
    }

    @Test
    void spacesInsideTheCodeAreIgnored() {
        givenPending(pending());

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, REQUESTER_ID, " 222 222 ");

        assertEquals(OtpSubmissionOutcome.CORRECT_WAITING_FOR_OTHER, result.getOutcome());
    }

    @Test
    void completionAfterTheWorkflowStoppedWaitingIsRecordedAsExpired() {
        OtpVerification record = pending();
        record.setVolunteerCodeVerified(true);
        givenPending(record);
        when(callback.sendSuccess(anyString(), anyMap())).thenReturn(false);

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, LEAD_ID, REQUESTER_CODE);

        assertEquals(OtpSubmissionOutcome.EXPIRED, result.getOutcome());
        assertEquals(OtpVerificationState.EXPIRED.name(), record.getState());
        assertFalse(result.isBothVerified());
    }

    @Test
    void failedResumeRollsBackSoTheUserCanSubmitAgain() {
        OtpVerification record = pending();
        record.setVolunteerCodeVerified(true);
        givenPending(record);
        when(callback.sendSuccess(anyString(), anyMap())).thenThrow(new IllegalStateException("throttled"));

        assertThrows(IllegalStateException.class, () -> service.submit(REQUEST_ID, LEAD_ID, REQUESTER_CODE));

        verify(txManager).rollback(any());
        verify(txManager, never()).commit(any());
    }

    @Test
    void concurrentWriteIsRetriedAgainstTheFreshRow() {
        // First read: nobody verified yet. The write loses a race with the other party,
        // whose confirmation is visible on the second read.
        OtpVerification stale = pending();
        OtpVerification fresh = pending();
        fresh.setVolunteerCodeVerified(true);
        when(repository.findByRequestIdAndState(REQUEST_ID, "PENDING"))
                .thenReturn(List.of(stale))
                .thenReturn(List.of(fresh));
        when(repository.saveAndFlush(stale)).thenThrow(new OptimisticLockingFailureException("version changed"));

        OtpSubmissionResultDTO result = service.submit(REQUEST_ID, LEAD_ID, REQUESTER_CODE);

        assertEquals(OtpSubmissionOutcome.VERIFIED, result.getOutcome());
        verify(callback, times(1)).sendSuccess(TOKEN, Map.of("result", "VERIFIED"));
        verify(repository, times(2)).findByRequestIdAndState(REQUEST_ID, "PENDING");
    }

    @Test
    void persistentConflictGivesUpAfterTheRetryLimit() {
        when(repository.findByRequestIdAndState(REQUEST_ID, "PENDING")).thenAnswer(inv -> List.of(pending()));
        when(repository.saveAndFlush(any())).thenThrow(new OptimisticLockingFailureException("version changed"));

        assertThrows(OptimisticLockingFailureException.class,
                () -> service.submit(REQUEST_ID, REQUESTER_ID, VOLUNTEER_CODE));

        verify(repository, times(OtpVerificationServiceImpl.MAX_CONFLICT_RETRIES))
                .findByRequestIdAndState(REQUEST_ID, "PENDING");
        verifyNoInteractions(callback);
    }

    @Test
    void blankIdsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.submit(" ", REQUESTER_ID, VOLUNTEER_CODE));
        assertThrows(IllegalArgumentException.class, () -> service.submit(REQUEST_ID, null, VOLUNTEER_CODE));
        verifyNoInteractions(repository, callback);
    }

    // --- helpers -------------------------------------------------------------

    private OtpVerification pending() {
        return OtpVerification.builder()
                .otpVerificationId(RECORD_ID)
                .requestId(REQUEST_ID)
                .requesterId(REQUESTER_ID)
                .leadVolunteerId(LEAD_ID)
                .requesterCodeHash(hasher.hash(RECORD_ID, OtpParty.REQUESTER, REQUESTER_CODE))
                .volunteerCodeHash(hasher.hash(RECORD_ID, OtpParty.LEAD_VOLUNTEER, VOLUNTEER_CODE))
                .requesterCodeAttemptsRemaining(3)
                .volunteerCodeAttemptsRemaining(3)
                .state(OtpVerificationState.PENDING.name())
                .expiresAt(ZonedDateTime.ofInstant(NOW, ZoneOffset.UTC).plusHours(1))
                .taskToken(TOKEN)
                .createdAt(ZonedDateTime.ofInstant(NOW, ZoneOffset.UTC).minusMinutes(5))
                .build();
    }

    private OtpVerification givenPending(OtpVerification record) {
        when(repository.findByRequestIdAndState(REQUEST_ID, "PENDING")).thenReturn(List.of(record));
        return record;
    }
}
