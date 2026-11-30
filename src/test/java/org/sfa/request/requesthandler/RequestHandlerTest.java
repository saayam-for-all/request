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
import org.sfa.request.response.SaayamResponse;
import org.sfa.request.dto.EnumsResponse;
import org.sfa.request.service.api.EnumService;
import org.sfa.request.service.api.RequestService;
import org.springframework.context.ApplicationContext;
import org.springframework.context.MessageSource;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
 * Tests for the Lambda entry points: AdditionalDetailsHandler and DeleteRequestHandler.
 *
 * Both handlers resolve their service through BaseRequestHandler's static context, so
 * they must share one mock in one test class: with a class each, whichever runs first
 * binds the static field and the other class's mock is ignored.
 *
 * BaseRequestHandler resolves its beans from SpringContext in a static initialiser,
 * which would boot the whole application. A mock ApplicationContext is installed into
 * SpringContext before the handler class is loaded, so the handler runs against a
 * mocked service with no Spring context and no database.
 */
class RequestHandlerTest {

    private static RequestService requestService;
    private static EnumService enumService;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String REQUEST_ID = "REQ-00-000-000-0001";
    private static final String CREATOR_ID = "SID-00-000-000-000-000-001";

    @BeforeAll
    static void installMockSpringContext() throws Exception {
        requestService = mock(RequestService.class);
        enumService = mock(EnumService.class);
        MessageSource messageSource = mock(MessageSource.class);
        when(messageSource.getMessage(anyString(), any(), any())).thenReturn("message");

        ApplicationContext applicationContext = mock(ApplicationContext.class);
        when(applicationContext.getBean(RequestService.class)).thenReturn(requestService);
        when(applicationContext.getBean(EnumService.class)).thenReturn(enumService);
        when(applicationContext.getBean(MessageSource.class)).thenReturn(messageSource);

        Field contextField = SpringContext.class.getDeclaredField("context");
        contextField.setAccessible(true);
        contextField.set(null, applicationContext);
    }

    @BeforeEach
    void resetService() {
        reset(requestService, enumService);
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

    @Test
    void returns200WithTheFields() throws Exception {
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
        assertTrue(bodyOf(response).get("success").asBoolean());
        verify(requestService).getAdditionalFieldsByRequestId(eq(REQUEST_ID), any());
    }

    @Test
    void missingRequestIdReturns400() {
        APIGatewayProxyResponseEvent response = new AdditionalDetailsHandler()
                .handleRequest(event("POST", "{}"), mock(Context.class));

        assertEquals(400, response.getStatusCode());
        verify(requestService, never()).getAdditionalFieldsByRequestId(anyString(), any());
    }

    @Test
    void unknownRequestReturns404() {
        when(requestService.getAdditionalFieldsByRequestId(anyString(), any()))
                .thenThrow(new NotFoundException("not found"));

        APIGatewayProxyResponseEvent response = new AdditionalDetailsHandler()
                .handleRequest(event("POST", "{\"requestId\":\"REQ-00-000-000-9999\"}"), mock(Context.class));

        assertEquals(404, response.getStatusCode());
    }

    @Test
    void optionsPreflightReturns200WithCorsHeaders() {
        APIGatewayProxyResponseEvent response =
                new AdditionalDetailsHandler().handleRequest(event("OPTIONS", null), mock(Context.class));

        assertEquals(200, response.getStatusCode());
        assertEquals("*", response.getHeaders().get("Access-Control-Allow-Origin"));
    }

    // ---------------- DeleteRequestHandler ----------------

    private String body(String requestId, String creatorId, String reason) {
        StringBuilder sb = new StringBuilder("{");
        if (requestId != null) sb.append("\"requestId\":\"").append(requestId).append("\",");
        if (creatorId != null) sb.append("\"creatorId\":\"").append(creatorId).append("\",");
        if (reason != null) sb.append("\"deletionReason\":\"").append(reason).append("\",");
        if (sb.charAt(sb.length() - 1) == ',') sb.deleteCharAt(sb.length() - 1);
        return sb.append("}").toString();
    }

    @Test
    void deletesUsingTheJsonBody() throws Exception {
        when(requestService.deleteRequest(anyString(), anyString(), anyString(), any()))
                .thenReturn(SaayamResponse.success(SaayamStatusCode.REQUEST_DELETED, "deleted", null));

        APIGatewayProxyResponseEvent response = new DeleteRequestHandler()
                .handleRequest(event("DELETE", body(REQUEST_ID, CREATOR_ID, "Duplicate request")), mock(Context.class));

        assertEquals(200, response.getStatusCode());
        JsonNode json = MAPPER.readTree(response.getBody());
        assertTrue(json.get("success").asBoolean());
        verify(requestService).deleteRequest(eq(CREATOR_ID), eq(REQUEST_ID), eq("Duplicate request"), any());
    }

    /**
     * Regression guard. The browser discards a cross-origin response that carries no
     * Access-Control-Allow-Origin header, so a delete that succeeded server-side still
     * surfaced as "Failed to delete request" on the webapp.
     */
    @Test
    void deleteSuccessCarriesCorsHeaders() {
        when(requestService.deleteRequest(anyString(), anyString(), anyString(), any()))
                .thenReturn(SaayamResponse.success(SaayamStatusCode.REQUEST_DELETED, "deleted", null));

        APIGatewayProxyResponseEvent response = new DeleteRequestHandler()
                .handleRequest(event("DELETE", body(REQUEST_ID, CREATOR_ID, "Duplicate request")), mock(Context.class));

        assertEquals(200, response.getStatusCode());
        assertNotNull(response.getHeaders(), "success response has no headers at all");
        assertEquals("*", response.getHeaders().get("Access-Control-Allow-Origin"));
        assertTrue(response.getHeaders().get("Access-Control-Allow-Methods").contains("DELETE"));
    }

    @Test
    void deleteErrorsAlsoCarryCorsHeaders() {
        APIGatewayProxyResponseEvent response = new DeleteRequestHandler()
                .handleRequest(event("DELETE", body(REQUEST_ID, CREATOR_ID, null)), mock(Context.class));

        assertEquals(400, response.getStatusCode());
        assertEquals("*", response.getHeaders().get("Access-Control-Allow-Origin"));
    }

    @Test
    void deleteOptionsPreflightReturns200WithCors() {
        APIGatewayProxyResponseEvent response = new DeleteRequestHandler()
                .handleRequest(event("OPTIONS", null), mock(Context.class));

        assertEquals(200, response.getStatusCode());
        assertEquals("*", response.getHeaders().get("Access-Control-Allow-Origin"));
        verify(requestService, never()).deleteRequest(anyString(), anyString(), anyString(), any());
    }

    @Test
    void deleteMissingRequestIdReturns400() {
        APIGatewayProxyResponseEvent response = new DeleteRequestHandler()
                .handleRequest(event("DELETE", body(null, CREATOR_ID, "Duplicate")), mock(Context.class));

        assertEquals(400, response.getStatusCode());
        verify(requestService, never()).deleteRequest(anyString(), anyString(), anyString(), any());
    }

    @Test
    void deleteMissingCreatorIdReturns400() {
        APIGatewayProxyResponseEvent response = new DeleteRequestHandler()
                .handleRequest(event("DELETE", body(REQUEST_ID, null, "Duplicate")), mock(Context.class));

        assertEquals(400, response.getStatusCode());
        verify(requestService, never()).deleteRequest(anyString(), anyString(), anyString(), any());
    }

    @Test
    void deleteMissingDeletionReasonReturns400() {
        APIGatewayProxyResponseEvent response = new DeleteRequestHandler()
                .handleRequest(event("DELETE", body(REQUEST_ID, CREATOR_ID, null)), mock(Context.class));

        assertEquals(400, response.getStatusCode());
        verify(requestService, never()).deleteRequest(anyString(), anyString(), anyString(), any());
    }

    @Test
    void alreadyDeletedReturns409() {
        when(requestService.deleteRequest(anyString(), anyString(), anyString(), any()))
                .thenThrow(new ConflictException("already deleted"));

        APIGatewayProxyResponseEvent response = new DeleteRequestHandler()
                .handleRequest(event("DELETE", body(REQUEST_ID, CREATOR_ID, "Duplicate")), mock(Context.class));

        assertEquals(409, response.getStatusCode());
    }

    @Test
    void requestOwnedBySomebodyElseReturns404() {
        when(requestService.deleteRequest(anyString(), anyString(), anyString(), any()))
                .thenThrow(new NotFoundException("not found"));

        APIGatewayProxyResponseEvent response = new DeleteRequestHandler()
                .handleRequest(event("DELETE", body(REQUEST_ID, "SID-00-000-000-000-000-999", "Not mine")), mock(Context.class));

        assertEquals(404, response.getStatusCode());
    }

    // ---------------- EnumHandler ----------------

    private APIGatewayProxyRequestEvent enumEvent(String method, String path) {
        return new APIGatewayProxyRequestEvent()
                .withHttpMethod(method)
                .withPath(path)
                .withHeaders(Map.of("Accept-Language", "en-US"));
    }

    @Test
    void enumHandlerReturnsAllFiveEnums() throws Exception {
        when(enumService.getAllEnums()).thenReturn(new EnumsResponse(
                Map.of(0, "SELF", 1, "OTHER"),
                Map.of(0, "LOW", 3, "CRITICAL"),
                Map.of(0, "CREATED", 5, "DELETED"),
                Map.of(0, "IN_PERSON", 1, "REMOTE"),
                Map.of(0, "NO", 1, "YES")));

        APIGatewayProxyResponseEvent response =
                new EnumHandler().handleRequest(enumEvent("GET", "/enums"), mock(Context.class));

        assertEquals(200, response.getStatusCode());
        JsonNode body = bodyOf(response);
        assertEquals("CREATED", body.get("requestStatus").get("0").asText());
        assertEquals("DELETED", body.get("requestStatus").get("5").asText());
        assertEquals("CRITICAL", body.get("requestPriority").get("3").asText());
        assertEquals("REMOTE", body.get("requestType").get("1").asText());
        assertEquals("OTHER", body.get("requestFor").get("1").asText());
        assertEquals("YES", body.get("requestIsLeadVolunteer").get("1").asText());
        verify(enumService).getAllEnums();
    }

    @Test
    void enumHandlerServesTheVersionedPathToo() {
        when(enumService.getAllEnums()).thenReturn(new EnumsResponse(
                Map.of(), Map.of(), Map.of(0, "CREATED"), Map.of(), Map.of()));

        APIGatewayProxyResponseEvent response = new EnumHandler()
                .handleRequest(enumEvent("GET", "/dev/requests/v0.0.1/enums"), mock(Context.class));

        assertEquals(200, response.getStatusCode());
    }

    @Test
    void enumHandlerRejectsAnUnknownPath() {
        APIGatewayProxyResponseEvent response = new EnumHandler()
                .handleRequest(enumEvent("GET", "/not-enums"), mock(Context.class));

        assertEquals(404, response.getStatusCode());
        verify(enumService, never()).getAllEnums();
    }

    @Test
    void enumHandlerOptionsPreflightReturns200() {
        APIGatewayProxyResponseEvent response = new EnumHandler()
                .handleRequest(enumEvent("OPTIONS", "/enums"), mock(Context.class));

        assertEquals(200, response.getStatusCode());
        assertEquals("*", response.getHeaders().get("Access-Control-Allow-Origin"));
    }
}
