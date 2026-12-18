package org.sfa.request.requesthandler;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sfa.request.dto.MatchVolunteersResultDTO;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.model.enums.MatchingRoute;
import org.sfa.request.service.api.MatchingWorkflowService;
import org.sfa.request.service.api.VolunteerAlertService;
import org.sfa.request.service.api.VolunteerEmailService;
import org.sfa.request.service.api.VolunteerNotFoundService;
import org.sfa.request.service.api.VolunteerNotFoundService.AlertResult;
import org.sfa.request.service.api.VolunteerNotFoundService.Outcome;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Request #94, row 5, run through the real workflow file: when the search finds nobody,
 * the request is marked VOLUNTEER_NOT_FOUND and the steward is alerted, as two steps.
 */
class VolunteerNotFoundWorkflowTest {

    private final MatchingWorkflowService matching = mock(MatchingWorkflowService.class);
    private final VolunteerAlertService volunteerAlerts = mock(VolunteerAlertService.class);
    private final VolunteerNotFoundService notFound = mock(VolunteerNotFoundService.class);
    private WorkflowRunner workflow;

    @BeforeEach
    void setUp() throws Exception {
        workflow = new WorkflowRunner(Map.of(
                "MatchVolunteers", input -> new MatchVolunteersHandler(matching).handleRequest(input, null),
                "AssignSelfLead", input -> new AssignSelfLeadHandler(matching).handleRequest(input, null),
                "NotifyVolunteers", input -> new NotifyVolunteersHandler(volunteerAlerts, mock(VolunteerEmailService.class)).handleRequest(input, null),
                "MarkVolunteerNotFound", input -> new MarkVolunteerNotFoundHandler(notFound).handleRequest(input, null),
                "AlertSteward", input -> new AlertStewardHandler(notFound).handleRequest(input, null)));
    }

    @Test
    void nobodyFoundIsMarkedThenTheStewardIsAlerted() {
        givenMatch(MatchingRoute.IN_PERSON);
        when(notFound.markNoMatch("REQ-1")).thenReturn(Outcome.MARKED);
        when(notFound.alertSteward("REQ-1")).thenReturn(AlertResult.SENT);

        assertEquals("NobodyFound", workflow.run("REQ-1"));
        assertEquals(List.of("MatchVolunteers", "ChooseRoute", "InPersonRoute", "AnyVolunteers",
                "MarkVolunteerNotFound", "NeedsStewardAlert", "AlertSteward", "NobodyFound"), workflow.visited);
        verifyNoInteractions(volunteerAlerts);
    }

    /** Every search route with no volunteers reaches row 5. */
    @Test
    void everySearchRouteWithNobodyReachesRowFive() {
        when(notFound.markNoMatch("REQ-1")).thenReturn(Outcome.MARKED);
        when(notFound.alertSteward("REQ-1")).thenReturn(AlertResult.SENT);
        for (MatchingRoute route : List.of(MatchingRoute.REMOTE, MatchingRoute.CALAMITY, MatchingRoute.IN_PERSON)) {
            workflow.visited.clear();
            givenMatch(route);
            assertEquals("NobodyFound", workflow.run("REQ-1"), route.name());
        }
        verify(notFound, times(3)).markNoMatch("REQ-1");
    }

    /** A self-led request has an empty list too, but it must never be marked VOLUNTEER_NOT_FOUND. */
    @Test
    void selfLedRequestNeverReachesRowFive() {
        givenMatch(MatchingRoute.SELF_LEAD);
        when(matching.assignSelfLead("REQ-1")).thenReturn("SID-1");

        assertEquals("SelfLeadAssigned", workflow.run("REQ-1"));
        verifyNoInteractions(notFound);
    }

    @Test
    void volunteersFoundNeverReachRowFive() {
        givenMatch(MatchingRoute.REMOTE, "VOL-1");

        assertEquals("VolunteersAlerted", workflow.run("REQ-1"));
        verifyNoInteractions(notFound);
    }

    /** Accepted, cancelled, or unknown: no status change, no alert. */
    @Test
    void outcomesThatChangedNothingSendNoAlert() {
        for (Outcome outcome : List.of(Outcome.NOT_WAITING, Outcome.REQUEST_NOT_FOUND)) {
            workflow.visited.clear();
            givenMatch(MatchingRoute.CALAMITY);
            when(notFound.markNoMatch("REQ-1")).thenReturn(outcome);

            assertEquals("RequestStopped", workflow.run("REQ-1"), outcome.name());
        }
        verify(notFound, never()).alertSteward("REQ-1");
    }

    /** Already VOLUNTEER_NOT_FOUND still alerts; the idempotency key makes a repeat harmless. */
    @Test
    void alreadyMarkedStillAlertsTheSteward() {
        givenMatch(MatchingRoute.IN_PERSON);
        when(notFound.markNoMatch("REQ-1")).thenReturn(Outcome.ALREADY_MARKED);
        when(notFound.alertSteward("REQ-1")).thenReturn(AlertResult.SENT);

        assertEquals("NobodyFound", workflow.run("REQ-1"));
        verify(notFound).alertSteward("REQ-1");
    }

    /**
     * The mark commits but its reply is lost, so the step fails and is retried. The retry sees
     * the request already marked; the steward must still be alerted, exactly once.
     */
    @Test
    void retriedMarkAfterALostReplyStillAlertsTheSteward() {
        givenMatch(MatchingRoute.CALAMITY);
        when(notFound.markNoMatch("REQ-1"))
                .thenThrow(new IllegalStateException("reply lost after commit"))
                .thenReturn(Outcome.ALREADY_MARKED);
        when(notFound.alertSteward("REQ-1")).thenReturn(AlertResult.SENT);

        assertEquals("NobodyFound", workflow.run("REQ-1"));
        verify(notFound, times(2)).markNoMatch("REQ-1");
        verify(notFound, times(1)).alertSteward("REQ-1");
    }

    /** Without the status row nobody would ever look at the request, so the steward still hears. */
    @Test
    void missingStatusRowStillAlertsTheSteward() {
        givenMatch(MatchingRoute.REMOTE);
        when(notFound.markNoMatch("REQ-1")).thenReturn(Outcome.STATUS_ROW_MISSING);
        when(notFound.alertSteward("REQ-1")).thenReturn(AlertResult.SENT);

        assertEquals("NobodyFound", workflow.run("REQ-1"));
        verify(notFound).alertSteward("REQ-1");
    }

    /** Gap B from the review: a failed alert is retried on its own; the status change is not repeated. */
    @Test
    void failedAlertIsRetriedWithoutMarkingAgain() {
        givenMatch(MatchingRoute.IN_PERSON);
        when(notFound.markNoMatch("REQ-1")).thenReturn(Outcome.MARKED);
        when(notFound.alertSteward("REQ-1"))
                .thenThrow(new IllegalStateException("Lambda throttled"))
                .thenThrow(new IllegalStateException("Lambda throttled"))
                .thenReturn(AlertResult.SENT);

        assertEquals("NobodyFound", workflow.run("REQ-1"));
        verify(notFound, times(1)).markNoMatch("REQ-1");
        verify(notFound, times(3)).alertSteward("REQ-1");
    }

    /** After 1 try + 4 retries the execution fails visibly, so it can be alarmed on. */
    @Test
    void alertThatKeepsFailingFailsTheExecution() {
        givenMatch(MatchingRoute.IN_PERSON);
        when(notFound.markNoMatch("REQ-1")).thenReturn(Outcome.MARKED);
        when(notFound.alertSteward("REQ-1")).thenThrow(new IllegalStateException("alert Lambda missing"));

        IllegalStateException failed = assertThrows(IllegalStateException.class, () -> workflow.run("REQ-1"));
        assertEquals("StewardAlertFailed", failed.getMessage());
        verify(notFound, times(5)).alertSteward("REQ-1");
        verify(notFound, times(1)).markNoMatch("REQ-1");
    }

    /** A temporary database error is retried: safe, because the update is guarded. */
    @Test
    void temporaryErrorWhileMarkingIsRetried() {
        givenMatch(MatchingRoute.IN_PERSON);
        when(notFound.markNoMatch("REQ-1"))
                .thenThrow(new IllegalStateException("connection reset"))
                .thenReturn(Outcome.MARKED);
        when(notFound.alertSteward("REQ-1")).thenReturn(AlertResult.SENT);

        assertEquals("NobodyFound", workflow.run("REQ-1"));
        verify(notFound, times(2)).markNoMatch("REQ-1");
        verify(notFound, times(1)).alertSteward("REQ-1");
    }

    /** Not configured is not an error to retry: it is logged and the execution ends normally. */
    @Test
    void alertNotConfiguredEndsWithoutRetrying() {
        givenMatch(MatchingRoute.IN_PERSON);
        when(notFound.markNoMatch("REQ-1")).thenReturn(Outcome.MARKED);
        when(notFound.alertSteward("REQ-1")).thenReturn(AlertResult.NOT_CONFIGURED);

        assertEquals("NobodyFound", workflow.run("REQ-1"));
        verify(notFound, times(1)).alertSteward("REQ-1");
    }

    /** A bad input is not retried. */
    @Test
    void badInputIsNotRetried() {
        givenMatch(MatchingRoute.IN_PERSON);
        when(notFound.markNoMatch("REQ-1")).thenThrow(new InvalidRequestException("requestId is required"));

        assertThrows(InvalidRequestException.class, () -> workflow.run("REQ-1"));
        verify(notFound, times(1)).markNoMatch("REQ-1");
    }

    private void givenMatch(MatchingRoute route, String... volunteers) {
        when(matching.matchVolunteers("REQ-1")).thenReturn(new MatchVolunteersResultDTO(
                route, "REQ-1", List.of(volunteers)));
    }
}
