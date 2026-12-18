package org.sfa.request.requesthandler;

import org.junit.jupiter.api.Test;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.service.api.VolunteerNotFoundService;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Request #94, row 5: the two Lambda entry points. */
class VolunteerNotFoundHandlersTest {

    private final VolunteerNotFoundService service = mock(VolunteerNotFoundService.class);

    @Test
    void markReturnsTheOutcomeForTheTrimmedRequestId() {
        when(service.markNoMatch("REQ-1")).thenReturn(VolunteerNotFoundService.Outcome.MARKED);

        Map<String, Object> result = new MarkVolunteerNotFoundHandler(service)
                .handleRequest(Map.of("requestId", " REQ-1 "), null);

        assertEquals(Map.of("requestId", "REQ-1", "outcome", "MARKED"), result);
    }

    @Test
    void alertReturnsTheResult() {
        when(service.alertSteward("REQ-1")).thenReturn(VolunteerNotFoundService.AlertResult.SENT);

        Map<String, Object> result = new AlertStewardHandler(service).handleRequest(Map.of("requestId", "REQ-1"), null);

        assertEquals(Map.of("requestId", "REQ-1", "alert", "SENT"), result);
    }

    /** InvalidRequestException, so the workflow does not retry a bad call. */
    @Test
    void missingOrBlankRequestIdIsRejected() {
        Map<String, Object> nullId = new HashMap<>();
        nullId.put("requestId", null);
        MarkVolunteerNotFoundHandler mark = new MarkVolunteerNotFoundHandler(service);
        AlertStewardHandler alert = new AlertStewardHandler(service);

        for (Map<String, Object> input : new Map[] {null, Map.of(), nullId, Map.of("requestId", "  "),
                Map.of("requestId", 42)}) {
            assertThrows(InvalidRequestException.class, () -> mark.handleRequest(input, null));
            assertThrows(InvalidRequestException.class, () -> alert.handleRequest(input, null));
        }
        verifyNoInteractions(service);
    }
}
