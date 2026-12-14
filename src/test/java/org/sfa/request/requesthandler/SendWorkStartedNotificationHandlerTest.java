package org.sfa.request.requesthandler;

import org.junit.jupiter.api.Test;
import org.sfa.request.dto.WorkStartedNotificationResultDTO;
import org.sfa.request.service.api.WorkStartedNotificationService;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SendWorkStartedNotificationHandlerTest {

    private final WorkStartedNotificationService service = mock(WorkStartedNotificationService.class);
    private final SendWorkStartedNotificationHandler handler = new SendWorkStartedNotificationHandler(service);

    @Test
    void mapsStepFunctionsInputToTheService() {
        Map<String, Object> input = new HashMap<>();
        input.put("requestId", "REQ-1");
        input.put("requesterId", "SID-REQUESTER");
        input.put("leadVolunteerId", "SID-LEAD");
        input.put("verification", Map.of("result", "VERIFIED")); // extra fields are ignored
        WorkStartedNotificationResultDTO expected = WorkStartedNotificationResultDTO.builder()
                .requestId("REQ-1").requesterNotified(true).leadVolunteerNotified(true).build();
        when(service.notifyWorkStarted("REQ-1", "SID-REQUESTER", "SID-LEAD")).thenReturn(expected);

        assertSame(expected, handler.handleRequest(input, null));
    }

    @Test
    void missingFieldsArePassedAsNullForTheServiceToReject() {
        when(service.notifyWorkStarted("REQ-1", null, null))
                .thenThrow(new IllegalArgumentException("requesterId is required"));

        assertThrows(IllegalArgumentException.class, () -> handler.handleRequest(Map.of("requestId", "REQ-1"), null));
    }

    @Test
    void nullInputIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> handler.handleRequest(null, null));
        verifyNoInteractions(service);
    }
}
