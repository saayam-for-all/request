package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.RequestStatus;
import org.sfa.request.model.enums.NoMatchPolicy;
import org.sfa.request.model.enums.RequestStatusEnum;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.repository.RequestStatusRepository;
import org.sfa.request.service.api.NotificationLambdaService;
import org.sfa.request.service.api.VolunteerNotFoundService.AlertResult;
import org.sfa.request.service.api.VolunteerNotFoundService.Outcome;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Request #94, row 5: a request whose matching ended with nobody moves from
 * MATCHING_VOLUNTEER to VOLUNTEER_NOT_FOUND (markNoMatch), and the steward is
 * alerted in a separate step (alertSteward).
 */
class VolunteerNotFoundServiceImplTest {

    private static final String REQUEST_ID = "REQ-1";

    private final RequestRepository requestRepository = mock(RequestRepository.class);
    private final RequestStatusRepository requestStatusRepository = mock(RequestStatusRepository.class);
    private final NotificationLambdaService notifications = mock(NotificationLambdaService.class);

    private VolunteerNotFoundServiceImpl service(NoMatchPolicy policy) {
        return new VolunteerNotFoundServiceImpl(requestRepository, requestStatusRepository, notifications, policy);
    }

    private Request existingRequest() {
        Request request = new Request();
        request.setRequestId(REQUEST_ID);
        when(requestRepository.findById(REQUEST_ID)).thenReturn(Optional.of(request));
        return request;
    }

    private void statusRowExists(boolean exists) {
        when(requestStatusRepository.existsById(RequestStatusEnum.VOLUNTEER_NOT_FOUND.getId())).thenReturn(exists);
    }

    private void updateReturns(int rows) {
        when(requestRepository.markVolunteerNotFoundIfUnassigned(anyString(), anyInt(), anyInt())).thenReturn(rows);
    }

    @Test
    void waitingRequestIsMarkedAndNothingIsSentYet() {
        existingRequest();
        statusRowExists(true);
        updateReturns(1);

        assertEquals(Outcome.MARKED, service(NoMatchPolicy.STEWARD_REVIEW).markNoMatch(REQUEST_ID));
        verifyNoInteractions(notifications);
    }

    /** The guard uses the live ids: only MATCHING_VOLUNTEER (1) moves, and it moves to 8. */
    @Test
    void updateUsesTheLiveStatusIds() {
        existingRequest();
        statusRowExists(true);
        updateReturns(1);

        service(NoMatchPolicy.STEWARD_REVIEW).markNoMatch(REQUEST_ID);

        verify(requestRepository).markVolunteerNotFoundIfUnassigned(REQUEST_ID, 1, 8);
    }

    /** A volunteer accepted first (or it was cancelled): nothing changes. */
    @Test
    void requestNoLongerWaitingIsLeftAlone() {
        existingRequest();
        statusRowExists(true);
        updateReturns(0);

        assertEquals(Outcome.NOT_WAITING, service(NoMatchPolicy.STEWARD_REVIEW).markNoMatch(REQUEST_ID));
    }

    @Test
    void unknownRequestChangesNothing() {
        when(requestRepository.findById(REQUEST_ID)).thenReturn(Optional.empty());

        assertEquals(Outcome.REQUEST_NOT_FOUND, service(NoMatchPolicy.STEWARD_REVIEW).markNoMatch(REQUEST_ID));
        verify(requestRepository, never()).markVolunteerNotFoundIfUnassigned(anyString(), anyInt(), anyInt());
    }

    /** Without the lookup row the update would fail on the foreign key, so it is skipped. */
    @Test
    void missingStatusRowSkipsTheUpdate() {
        existingRequest();
        statusRowExists(false);

        assertEquals(Outcome.STATUS_ROW_MISSING, service(NoMatchPolicy.STEWARD_REVIEW).markNoMatch(REQUEST_ID));
        verify(requestRepository, never()).markVolunteerNotFoundIfUnassigned(anyString(), anyInt(), anyInt());
    }

    /** A second execution for the same request: reported as such. */
    @Test
    void alreadyMarkedRequestIsReportedAsSuch() {
        Request request = existingRequest();
        RequestStatus notFound = new RequestStatus();
        notFound.setRequestStatusId(RequestStatusEnum.VOLUNTEER_NOT_FOUND.getId());
        request.setRequestStatus(notFound);
        statusRowExists(true);
        updateReturns(0);

        assertEquals(Outcome.ALREADY_MARKED, service(NoMatchPolicy.STEWARD_REVIEW).markNoMatch(REQUEST_ID));
    }

    @Test
    void alertIsSentForTheRequest() {
        Request request = existingRequest();
        when(notifications.notifyVolunteerNotFound(request, false)).thenReturn(true);

        assertEquals(AlertResult.SENT, service(NoMatchPolicy.STEWARD_REVIEW).alertSteward(REQUEST_ID));
    }

    @Test
    void alertNotConfiguredIsReported() {
        existingRequest();
        when(notifications.notifyVolunteerNotFound(any(), anyBoolean())).thenReturn(false);

        assertEquals(AlertResult.NOT_CONFIGURED, service(NoMatchPolicy.STEWARD_REVIEW).alertSteward(REQUEST_ID));
    }

    /** The failure must reach the workflow, which retries it. */
    @Test
    void alertFailureIsThrownForTheWorkflowToRetry() {
        existingRequest();
        when(notifications.notifyVolunteerNotFound(any(), anyBoolean())).thenThrow(new IllegalStateException("throttled"));

        assertThrows(IllegalStateException.class, () -> service(NoMatchPolicy.STEWARD_REVIEW).alertSteward(REQUEST_ID));
    }

    @Test
    void alertForUnknownRequestSendsNothing() {
        when(requestRepository.findById(REQUEST_ID)).thenReturn(Optional.empty());

        assertEquals(AlertResult.REQUEST_NOT_FOUND, service(NoMatchPolicy.STEWARD_REVIEW).alertSteward(REQUEST_ID));
        verifyNoInteractions(notifications);
    }

    @Test
    void notifyRequesterPolicyAsksForTheRequesterMessage() {
        Request request = existingRequest();

        service(NoMatchPolicy.NOTIFY_REQUESTER).alertSteward(REQUEST_ID);

        verify(notifications).notifyVolunteerNotFound(request, true);
    }

    @Test
    void stewardReviewPolicyNeverAsksForTheRequesterMessage() {
        Request request = existingRequest();

        service(NoMatchPolicy.STEWARD_REVIEW).alertSteward(REQUEST_ID);

        verify(notifications).notifyVolunteerNotFound(request, false);
    }
}
