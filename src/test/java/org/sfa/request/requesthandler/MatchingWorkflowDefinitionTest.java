package org.sfa.request.requesthandler;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sfa.request.dto.MatchVolunteersResultDTO;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.model.enums.MatchingRoute;
import org.sfa.request.service.api.MatchingWorkflowService;
import org.sfa.request.service.api.VolunteerAlertService;
import org.sfa.request.service.api.VolunteerEmailService;
import org.sfa.request.service.api.VolunteerNotFoundService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Follows every path through volunteer-matching-v2.asl.json, using the real handlers. */
class MatchingWorkflowDefinitionTest {

    private final MatchingWorkflowService matching = mock(MatchingWorkflowService.class);
    private final VolunteerAlertService alerts = mock(VolunteerAlertService.class);
    private final VolunteerNotFoundService notFound = mock(VolunteerNotFoundService.class);
    private WorkflowRunner workflow;

    @BeforeEach
    void setUp() throws Exception {
        when(notFound.markNoMatch("REQ-1")).thenReturn(VolunteerNotFoundService.Outcome.MARKED);
        when(notFound.alertSteward("REQ-1")).thenReturn(VolunteerNotFoundService.AlertResult.SENT);
        workflow = new WorkflowRunner(Map.of(
                "MatchVolunteers", input -> new MatchVolunteersHandler(matching).handleRequest(input, null),
                "AssignSelfLead", input -> new AssignSelfLeadHandler(matching).handleRequest(input, null),
                "NotifyVolunteers", input -> new NotifyVolunteersHandler(alerts, mock(VolunteerEmailService.class)).handleRequest(input, null),
                "MarkVolunteerNotFound", input -> new MarkVolunteerNotFoundHandler(notFound).handleRequest(input, null),
                "AlertSteward", input -> new AlertStewardHandler(notFound).handleRequest(input, null)));
    }

    @Test
    void matchedVolunteersAreAlerted() {
        givenMatch(MatchingRoute.IN_PERSON, "VOL-1", "VOL-2");

        assertEquals("VolunteersAlerted", workflow.run("REQ-1"));
        verify(alerts).saveAlerts("REQ-1", List.of("VOL-1", "VOL-2"));
    }

    @Test
    void eachRouteShowsInTheWorkflow() {
        givenMatch(MatchingRoute.REMOTE, "VOL-1");
        assertEquals("VolunteersAlerted", workflow.run("REQ-1"));
        assertEquals(List.of("MatchVolunteers", "ChooseRoute", "RemoteRoute", "AnyVolunteers", "NotifyVolunteers",
                "VolunteersAlerted"), workflow.visited);

        for (MatchingRoute route : List.of(MatchingRoute.CALAMITY, MatchingRoute.IN_PERSON)) {
            workflow.visited.clear();
            givenMatch(route);
            assertEquals("NobodyFound", workflow.run("REQ-1"));
            assertEquals(route == MatchingRoute.CALAMITY ? "CalamityRoute" : "InPersonRoute", workflow.visited.get(2));
        }
    }

    @Test
    void theCreatorLeads() {
        givenMatch(MatchingRoute.SELF_LEAD);
        when(matching.assignSelfLead("REQ-1")).thenReturn("SID-1");

        assertEquals("SelfLeadAssigned", workflow.run("REQ-1"));
        assertEquals(List.of("MatchVolunteers", "ChooseRoute", "AssignSelfLead", "SelfLeadAssigned"), workflow.visited);
        verifyNoInteractions(alerts);
    }

    @Test
    void nobodyMatches() {
        givenMatch(MatchingRoute.CALAMITY);

        assertEquals("NobodyFound", workflow.run("REQ-1"));
        verifyNoInteractions(alerts);
    }

    @Test
    void aRequestThatIsAlreadyHandledStopsQuietly() {
        when(matching.matchVolunteers("REQ-1")).thenThrow(new ConflictException("handled"));

        assertEquals("RequestStopped", workflow.run("REQ-1"));
    }

    @Test
    void otherErrorsFailTheWorkflow() {
        when(matching.matchVolunteers("REQ-1")).thenThrow(new IllegalStateException("database down"));

        assertThrows(IllegalStateException.class, () -> workflow.run("REQ-1"));
    }

    /** NotifyVolunteers retries only when nothing was saved; the other steps never retry a stopped or unknown request. */
    @Test
    @SuppressWarnings("unchecked")
    void retriesAreOnlyWhereTheyAreSafe() {
        var notify = (List<Map<String, Object>>) ((Map<String, Object>) workflow.states.get("NotifyVolunteers")).get("Retry");
        assertEquals(List.of("org.sfa.request.exception.types.AlertsNotSavedException"), notify.get(0).get("ErrorEquals"));
        assertEquals(2, notify.get(0).get("MaxAttempts"));
        assertEquals(List.of("States.ALL"), notify.get(1).get("ErrorEquals"));
        assertEquals(0, notify.get(1).get("MaxAttempts"));
        for (String step : List.of("MatchVolunteers", "AssignSelfLead")) {
            var retry = (List<Map<String, Object>>) ((Map<String, Object>) workflow.states.get(step)).get("Retry");
            assertEquals(0, retry.get(0).get("MaxAttempts"));
            assertTrue(((List<String>) retry.get(0).get("ErrorEquals")).contains("org.sfa.request.exception.types.NotFoundException"), step);
        }
    }

    @Test
    void everyErrorClassInTheFileExists() throws Exception {
        var names = new java.util.TreeSet<String>();
        var matcher = java.util.regex.Pattern.compile("org\\.sfa[\\w.]+").matcher(workflow.states.toString());
        while (matcher.find()) {
            names.add(matcher.group());
        }
        assertFalse(names.isEmpty());
        for (String name : names) {
            Class.forName(name);
        }
    }

    private void givenMatch(MatchingRoute route, String... volunteers) {
        when(matching.matchVolunteers("REQ-1")).thenReturn(new MatchVolunteersResultDTO(
                route, "REQ-1", List.of(volunteers)));
    }
}
