package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.sfa.request.config.ObjectMapperConfig;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.service.impl.SubmitReassignmentDecisionService;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SubmitReassignmentDecisionHandlerTest {

    private static final APIGatewayProxyResponseEvent ERROR_RESPONSE =
            new APIGatewayProxyResponseEvent().withStatusCode(599);

    private final SubmitReassignmentDecisionService service = mock(SubmitReassignmentDecisionService.class);
    private final List<Exception> errors = new ArrayList<>();
    private final SubmitReassignmentDecisionHandler handler = new SubmitReassignmentDecisionHandler(
            service, (ex, context) -> {
                errors.add(ex);
                return ERROR_RESPONSE;
            });

    @Test
    void recordsTheAdminDecisionAndReturnsSuccess() throws Exception {
        when(service.submit("REQ-1", "ADMIN-1", true)).thenReturn(true);

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(body("{\"requestId\":\"REQ-1\",\"adminId\":\"ADMIN-1\",\"approved\":true}"), null);

        assertEquals(200, response.getStatusCode());
        JsonNode json = ObjectMapperConfig.getObjectMapper().readTree(response.getBody());
        assertTrue(json.path("success").asBoolean());
        assertEquals(true, json.path("data").path("approved").asBoolean());
        verify(service).submit("REQ-1", "ADMIN-1", true);
        assertTrue(errors.isEmpty());
    }

    @Test
    void passesADenial() {
        handler.handleRequest(body("{\"requestId\":\"REQ-1\",\"adminId\":\"ADMIN-1\",\"approved\":false}"), null);

        verify(service).submit("REQ-1", "ADMIN-1", false);
    }

    @Test
    void rejectsApprovedThatIsNotABoolean() {
        APIGatewayProxyResponseEvent response =
                handler.handleRequest(body("{\"requestId\":\"REQ-1\",\"adminId\":\"ADMIN-1\",\"approved\":\"yes\"}"), null);

        assertSame(ERROR_RESPONSE, response);
        assertInstanceOf(InvalidRequestException.class, errors.get(0));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsAMissingBody() {
        handler.handleRequest(new APIGatewayProxyRequestEvent(), null);

        assertInstanceOf(InvalidRequestException.class, errors.get(0));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsMalformedJson() {
        handler.handleRequest(body("{not json"), null);

        assertInstanceOf(InvalidRequestException.class, errors.get(0));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsAJsonNullBody() {
        handler.handleRequest(body("null"), null);

        assertInstanceOf(InvalidRequestException.class, errors.get(0));
        verifyNoInteractions(service);
    }

    @Test
    void passesServiceErrorsToTheErrorResponder() {
        ConflictException conflict = new ConflictException("no longer pending");
        when(service.submit("REQ-1", "ADMIN-1", true)).thenThrow(conflict);

        APIGatewayProxyResponseEvent response =
                handler.handleRequest(body("{\"requestId\":\"REQ-1\",\"adminId\":\"ADMIN-1\",\"approved\":true}"), null);

        assertSame(ERROR_RESPONSE, response);
        assertSame(conflict, errors.get(0));
    }

    private static APIGatewayProxyRequestEvent body(String json) {
        return new APIGatewayProxyRequestEvent().withBody(json);
    }
}
