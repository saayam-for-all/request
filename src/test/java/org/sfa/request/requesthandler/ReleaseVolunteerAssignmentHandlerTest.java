package org.sfa.request.requesthandler;

import org.junit.jupiter.api.Test;
import org.sfa.request.service.impl.ReleaseVolunteerAssignmentService;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReleaseVolunteerAssignmentHandlerTest {

    @Test
    void passesTheStepFunctionsInputToTheReleaseService() {
        ReleaseVolunteerAssignmentService service = mock(ReleaseVolunteerAssignmentService.class);
        when(service.release("REQ-1", "VOL-1")).thenReturn(true);
        ReleaseVolunteerAssignmentHandler handler = new ReleaseVolunteerAssignmentHandler(service);

        Map<String, Object> result = handler.handleRequest(
                Map.of("requestId", "REQ-1", "volunteerId", "VOL-1"), null);

        assertEquals(Map.of("released", true), result);
        verify(service).release("REQ-1", "VOL-1");
    }
}
