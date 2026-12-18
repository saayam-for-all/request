package org.sfa.request.requesthandler;

import org.junit.jupiter.api.Test;
import org.sfa.request.service.api.StatusUpdateResult;
import org.sfa.request.service.impl.UpdateRequestStatusService;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UpdateRequestStatusHandlerTest {

    @Test
    void passesTheStepFunctionsInputToTheStatusService() {
        UpdateRequestStatusService service = mock(UpdateRequestStatusService.class);
        when(service.update("REQ-1", "VOLUNTEER_REASSIGNMENT", "IN_PROGRESS"))
                .thenReturn(new StatusUpdateResult(true, "VOLUNTEER_REASSIGNMENT"));
        UpdateRequestStatusHandler handler = new UpdateRequestStatusHandler(service);

        Map<String, Object> result = handler.handleRequest(Map.of(
                "requestId", "REQ-1",
                "targetStatus", "VOLUNTEER_REASSIGNMENT",
                "expectedCurrentStatus", "IN_PROGRESS"
        ), null);

        assertEquals(true, result.get("updated"));
        assertEquals("VOLUNTEER_REASSIGNMENT", result.get("currentStatus"));
        verify(service).update("REQ-1", "VOLUNTEER_REASSIGNMENT", "IN_PROGRESS");
    }
}