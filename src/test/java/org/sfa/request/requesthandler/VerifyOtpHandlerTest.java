package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.sfa.request.dto.OtpSubmissionResultDTO;
import org.sfa.request.model.enums.OtpSubmissionOutcome;
import org.sfa.request.service.api.OtpVerificationService;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class VerifyOtpHandlerTest {

    private final OtpVerificationService service = mock(OtpVerificationService.class);
    private final VerifyOtpHandler handler = new VerifyOtpHandler(service);
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void passesPathAndBodyToTheServiceAndReturnsTheOutcome() throws Exception {
        when(service.submit("REQ-1", "SID-REQUESTER", "222222")).thenReturn(result(OtpSubmissionOutcome.VERIFIED));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(event("REQ-1", "{\"userId\":\"SID-REQUESTER\",\"code\":\"222222\"}"), null);

        assertEquals(200, response.getStatusCode());
        JsonNode body = mapper.readTree(response.getBody());
        assertEquals("VERIFIED", body.get("outcome").asText());
        assertEquals("REQ-1", body.get("requestId").asText());
        assertEquals("*", response.getHeaders().get("Access-Control-Allow-Origin"));
    }

    @Test
    void httpStatusFollowsTheOutcome() {
        when(service.submit(any(), any(), any())).thenReturn(result(OtpSubmissionOutcome.NOT_A_PARTY));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(event("REQ-1", "{\"userId\":\"X\",\"code\":\"222222\"}"), null);

        assertEquals(403, response.getStatusCode());
    }

    @Test
    void missingBodyIsBadRequest() {
        APIGatewayProxyResponseEvent response = handler.handleRequest(event("REQ-1", null), null);

        assertEquals(400, response.getStatusCode());
        verifyNoInteractions(service);
    }

    @Test
    void invalidJsonIsBadRequestAndDoesNotEchoTheBody() {
        APIGatewayProxyResponseEvent response = handler.handleRequest(event("REQ-1", "{\"code\":\"123456\""), null);

        assertEquals(400, response.getStatusCode());
        assertFalse(response.getBody().contains("123456"));
        verifyNoInteractions(service);
    }

    @Test
    void serviceRejectingInputIsBadRequest() {
        when(service.submit(any(), any(), any())).thenThrow(new IllegalArgumentException("userId is required"));

        APIGatewayProxyResponseEvent response = handler.handleRequest(event("REQ-1", "{\"code\":\"222222\"}"), null);

        assertEquals(400, response.getStatusCode());
        assertTrue(response.getBody().contains("userId is required"));
    }

    @Test
    void unexpectedFailureIsRetryable503() {
        when(service.submit(any(), any(), any())).thenThrow(new IllegalStateException("throttled"));

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(event("REQ-1", "{\"userId\":\"SID-LEAD\",\"code\":\"111111\"}"), null);

        assertEquals(503, response.getStatusCode());
        assertFalse(response.getBody().contains("111111"));
    }

    private static APIGatewayProxyRequestEvent event(String requestId, String body) {
        return new APIGatewayProxyRequestEvent()
                .withPathParameters(Map.of("requestId", requestId))
                .withBody(body);
    }

    private static OtpSubmissionResultDTO result(OtpSubmissionOutcome outcome) {
        return OtpSubmissionResultDTO.builder()
                .requestId("REQ-1")
                .outcome(outcome)
                .message(outcome.getMessage())
                .build();
    }
}
