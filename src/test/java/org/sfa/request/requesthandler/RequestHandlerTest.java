package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sfa.request.config.SpringContext;
import org.sfa.request.constant.SaayamStatusCode;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.Request;
import org.sfa.request.response.SaayamResponse;
import org.sfa.request.service.api.RequestService;
import org.springframework.context.ApplicationContext;
import org.springframework.context.MessageSource;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests for the Lambda proxy handlers deployed to AWS: CreateRequestHandler,
 * AdditionalDetailsHandler and DeleteRequestHandler.
 *
 * BaseRequestHandler resolves its beans from SpringContext in a static initialiser,
 * which would boot the whole application. Instead a mock ApplicationContext is
 * installed into SpringContext before any handler class is loaded, so the handlers
 * run against mocked services with no Spring context and no database.
 */
class RequestHandlerTest {

    private static RequestService requestService;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String REQUEST_ID = "REQ-00-000-000-0001";
    private static final String REQUESTER = "SID-00-000-000-000-000-001";

    @BeforeAll
    static void installMockSpringContext() throws Exception {
        requestService = mock(RequestService.class);
        MessageSource messageSource = mock(MessageSource.class);
        when(messageSource.getMessage(anyString(), any(), any())).thenReturn("message");

        ApplicationContext applicationContext = mock(ApplicationContext.class);
        when(applicationContext.getBean(RequestService.class)).thenReturn(requestService);
        when(applicationContext.getBean(MessageSource.class)).thenReturn(messageSource);

        Field contextField = SpringContext.class.getDeclaredField("context");
        contextField.setAccessible(true);
        contextField.set(null, applicationContext);
    }

    @BeforeEach
    void resetService() {
        reset(requestService);
    }

    private APIGatewayProxyRequestEvent event(String method, String body) {
        return new APIGatewayProxyRequestEvent()
                .withHttpMethod(method)
                .withHeaders(Map.of("Accept-Language", "en-US"))
                .withBody(body);
    }

    private JsonNode bodyOf(APIGatewayProxyResponseEvent response) throws Exception {
        return MAPPER.readTree(response.getBody());
    }

    // ---------------- CreateRequestHandler ----------------

    @Test
    void createRequestHandler_returns201OnSuccess() throws Exception {
        Request created = new Request();
        created.setRequestId(REQUEST_ID);
        when(requestService.createRequest(anyString(), any(), any()))
                .thenReturn(SaayamResponse.success(SaayamStatusCode.REQUEST_CREATED, "created", created));

        String body = "{\"requesterId\":\"" + REQUESTER + "\","
                + "\"requestSubject\":\"Meal prep help\","
                + "\"requestDescription\":\"Need help preparing meals\","
                + "\"requestPriority\":{\"requestPriorityId\":2},"
                + "\"requestType\":{\"requestTypeId\":1},"
                + "\"requestFor\":{\"requestForId\":1},"
                + "\"requestStatus\":{\"requestStatusId\":1},"
                + "\"helpCategory\":{\"catId\":\"1.3.1\"}}";

        APIGatewayProxyResponseEvent response =
                new CreateRequestHandler().handleRequest(event("POST", body), mock(Context.class));

        assertEquals(201, response.getStatusCode());
        assertTrue(bodyOf(response).get("success").asBoolean());
        verify(requestService).createRequest(eq(REQUESTER), any(), any());
    }

    @Test
    void createRequestHandler_missingRequesterId_returns400() throws Exception {
        APIGatewayProxyResponseEvent response = new CreateRequestHandler()
                .handleRequest(event("POST", "{\"requestSubject\":\"x\"}"), mock(Context.class));

        assertEquals(400, response.getStatusCode());
        verify(requestService, never()).createRequest(anyString(), any(), any());
    }

    @Test
    void createRequestHandler_optionsPreflight_returns200WithCorsHeaders() {
        APIGatewayProxyResponseEvent response =
                new CreateRequestHandler().handleRequest(event("OPTIONS", null), mock(Context.class));

        assertEquals(200, response.getStatusCode());
        assertEquals("*", response.getHeaders().get("Access-Control-Allow-Origin"));
    }

    // ---------------- AdditionalDetailsHandler ----------------

    @Test
    void additionalDetailsHandler_returns200WithFields() throws Exception {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("1.3.1.A", List.of("1.3.1.A.3", "1.3.1.A.4"));
        fields.put("1.3.1.D", "English");
        when(requestService.getAdditionalFieldsByRequestId(anyString(), any()))
                .thenReturn(SaayamResponse.success(SaayamStatusCode.SUCCESS, "found", fields));

        APIGatewayProxyResponseEvent response = new AdditionalDetailsHandler()
                .handleRequest(event("POST", "{\"requestId\":\"" + REQUEST_ID + "\"}"), mock(Context.class));

        assertEquals(200, response.getStatusCode());
        JsonNode data = bodyOf(response).get("data");
        assertEquals("English", data.get("1.3.1.D").asText());
        assertEquals("1.3.1.A.3", data.get("1.3.1.A").get(0).asText());
        verify(requestService).getAdditionalFieldsByRequestId(eq(REQUEST_ID), any());
    }

    @Test
    void additionalDetailsHandler_missingRequestId_returns400() {
        APIGatewayProxyResponseEvent response = new AdditionalDetailsHandler()
                .handleRequest(event("POST", "{}"), mock(Context.class));

        assertEquals(400, response.getStatusCode());
        verify(requestService, never()).getAdditionalFieldsByRequestId(anyString(), any());
    }

    @Test
    void additionalDetailsHandler_unknownRequest_returns404() {
        when(requestService.getAdditionalFieldsByRequestId(anyString(), any()))
                .thenThrow(new NotFoundException("not found"));

        APIGatewayProxyResponseEvent response = new AdditionalDetailsHandler()
                .handleRequest(event("POST", "{\"requestId\":\"REQ-00-000-000-9999\"}"), mock(Context.class));

        assertEquals(404, response.getStatusCode());
    }

    // ---------------- DeleteRequestHandler ----------------

    @Test
    void deleteRequestHandler_returns200AndPassesReason() throws Exception {
        when(requestService.deleteRequest(anyString(), anyString(), anyString(), any()))
                .thenReturn(SaayamResponse.success(SaayamStatusCode.REQUEST_DELETED, "deleted", null));

        String body = "{\"requestId\":\"" + REQUEST_ID + "\",\"requesterId\":\"" + REQUESTER
                + "\",\"deletionReason\":\"Duplicate request\"}";
        APIGatewayProxyResponseEvent response =
                new DeleteRequestHandler().handleRequest(event("DELETE", body), mock(Context.class));

        assertEquals(200, response.getStatusCode());
        assertTrue(bodyOf(response).get("success").asBoolean());
        verify(requestService).deleteRequest(eq(REQUESTER), eq(REQUEST_ID), eq("Duplicate request"), any());
    }

    @Test
    void deleteRequestHandler_missingDeletionReason_returns400() {
        String body = "{\"requestId\":\"" + REQUEST_ID + "\",\"requesterId\":\"" + REQUESTER + "\"}";
        APIGatewayProxyResponseEvent response =
                new DeleteRequestHandler().handleRequest(event("DELETE", body), mock(Context.class));

        assertEquals(400, response.getStatusCode());
        verify(requestService, never()).deleteRequest(anyString(), anyString(), anyString(), any());
    }

    @Test
    void deleteRequestHandler_missingRequesterId_returns400() {
        String body = "{\"requestId\":\"" + REQUEST_ID + "\",\"deletionReason\":\"Duplicate\"}";
        APIGatewayProxyResponseEvent response =
                new DeleteRequestHandler().handleRequest(event("DELETE", body), mock(Context.class));

        assertEquals(400, response.getStatusCode());
        verify(requestService, never()).deleteRequest(anyString(), anyString(), anyString(), any());
    }

    @Test
    void deleteRequestHandler_missingRequestId_returns400() {
        APIGatewayProxyResponseEvent response = new DeleteRequestHandler().handleRequest(
                event("DELETE", "{\"requesterId\":\"" + REQUESTER + "\",\"deletionReason\":\"Duplicate\"}"),
                mock(Context.class));

        assertEquals(400, response.getStatusCode());
        verify(requestService, never()).deleteRequest(anyString(), anyString(), anyString(), any());
    }

    @Test
    void deleteRequestHandler_alreadyDeleted_returns409() {
        when(requestService.deleteRequest(anyString(), anyString(), anyString(), any()))
                .thenThrow(new ConflictException("already deleted"));

        String body = "{\"requestId\":\"" + REQUEST_ID + "\",\"requesterId\":\"" + REQUESTER
                + "\",\"deletionReason\":\"Duplicate\"}";
        APIGatewayProxyResponseEvent response =
                new DeleteRequestHandler().handleRequest(event("DELETE", body), mock(Context.class));

        assertEquals(409, response.getStatusCode());
    }

    @Test
    void deleteRequestHandler_unknownRequest_returns404() {
        // a request owned by somebody else surfaces as not found
        when(requestService.deleteRequest(anyString(), anyString(), anyString(), any()))
                .thenThrow(new NotFoundException("not found"));

        String body = "{\"requestId\":\"REQ-00-000-000-9999\",\"requesterId\":\"" + REQUESTER
                + "\",\"deletionReason\":\"Duplicate\"}";
        APIGatewayProxyResponseEvent response =
                new DeleteRequestHandler().handleRequest(event("DELETE", body), mock(Context.class));

        assertEquals(404, response.getStatusCode());
    }

    @Test
    void deleteRequestHandler_optionsPreflight_returns200() {
        APIGatewayProxyResponseEvent response =
                new DeleteRequestHandler().handleRequest(event("OPTIONS", null), mock(Context.class));

        assertEquals(200, response.getStatusCode());
        assertEquals("*", response.getHeaders().get("Access-Control-Allow-Origin"));
    }
}
