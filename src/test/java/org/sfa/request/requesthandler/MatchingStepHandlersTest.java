package org.sfa.request.requesthandler;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.sfa.request.dto.MatchVolunteersResultDTO;
import org.sfa.request.exception.types.AlertsNotSavedException;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.enums.MatchingRoute;
import org.sfa.request.service.api.MatchingWorkflowService;
import org.sfa.request.service.api.VolunteerAlertService;
import org.sfa.request.service.api.VolunteerEmailService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The JSON contract between the Step Function and the two matching steps (issue #94). */
class MatchingStepHandlersTest {

    private final MatchingWorkflowService service = mock(MatchingWorkflowService.class);
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void matchVolunteersReturnsTheJsonTheWorkflowReads() throws Exception {
        when(service.matchVolunteers("REQ-1")).thenReturn(
                new MatchVolunteersResultDTO(MatchingRoute.REMOTE, "REQ-1", List.of("SID-2")));

        Map<String, Object> output =
                new MatchVolunteersHandler(service).handleRequest(Map.of("requestId", "REQ-1"), null);

        assertEquals(mapper.readTree("""
                {"route":"REMOTE","requestId":"REQ-1","volunteers":[{"user_id":"SID-2"}]}
                """), mapper.readTree(mapper.writeValueAsString(output)));
    }

    @Test
    void assignSelfLeadReturnsTheLead() {
        when(service.assignSelfLead("REQ-1")).thenReturn("SID-1");

        assertEquals(Map.of("requestId", "REQ-1", "leadVolunteerId", "SID-1"),
                new AssignSelfLeadHandler(service).handleRequest(Map.of("requestId", "REQ-1"), null));
    }

    /** The workflow can only retry or catch an error that leaves the Lambda. */
    @Test
    void errorsReachTheWorkflow() {
        when(service.matchVolunteers("REQ-1")).thenThrow(new NotFoundException("missing"));

        assertThrows(NotFoundException.class,
                () -> new MatchVolunteersHandler(service).handleRequest(Map.of("requestId", "REQ-1"), null));
    }

    @Test
    void missingRequestIdIsRejected() {
        assertThrows(InvalidRequestException.class,
                () -> new MatchVolunteersHandler(service).handleRequest(Map.of(), null));
        assertThrows(InvalidRequestException.class,
                () -> new AssignSelfLeadHandler(service).handleRequest(null, null));
        verifyNoInteractions(service);
    }

    @Test
    void notifySavesAlertsBeforeSendingEmails() {
        VolunteerAlertService alerts = mock(VolunteerAlertService.class);
        VolunteerEmailService emails = mock(VolunteerEmailService.class);
        when(alerts.saveAlerts("REQ-1", List.of("VOL-1"))).thenReturn(1);

        Map<String, Object> output = new NotifyVolunteersHandler(alerts, emails).handleRequest(
                Map.of("requestId", "REQ-1", "volunteers", List.of(Map.of("user_id", "VOL-1"))), null);

        assertEquals(Map.of("requestId", "REQ-1", "alerted", 1, "emailed", 0), output);
        var order = org.mockito.Mockito.inOrder(alerts, emails);
        order.verify(alerts).saveAlerts("REQ-1", List.of("VOL-1"));
        order.verify(emails).sendEmails("REQ-1", List.of("VOL-1"));
    }

    @Test
    void noEmailsWhenSavingAlertsFails() {
        VolunteerAlertService alerts = mock(VolunteerAlertService.class);
        VolunteerEmailService emails = mock(VolunteerEmailService.class);
        when(alerts.saveAlerts("REQ-1", List.of("VOL-1"))).thenThrow(new IllegalStateException("db down"));

        AlertsNotSavedException e = assertThrows(AlertsNotSavedException.class, () -> new NotifyVolunteersHandler(alerts, emails)
                .handleRequest(Map.of("requestId", "REQ-1", "volunteers", List.of(Map.of("user_id", "VOL-1"))), null));
        assertEquals("db down", e.getCause().getMessage());
        verifyNoInteractions(emails);
    }

    /** A request that stopped waiting is not a failure to retry: the workflow catches it and stops. */
    @Test
    void aStoppedRequestIsPassedOnAsItIs() {
        VolunteerAlertService alerts = mock(VolunteerAlertService.class);
        when(alerts.saveAlerts("REQ-1", List.of("VOL-1"))).thenThrow(new ConflictException("cancelled"));

        assertThrows(ConflictException.class, () -> new NotifyVolunteersHandler(alerts, mock(VolunteerEmailService.class))
                .handleRequest(Map.of("requestId", "REQ-1", "volunteers", List.of(Map.of("user_id", "VOL-1"))), null));
    }
}
