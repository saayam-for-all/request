package org.sfa.request.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sfa.request.model.entity.HelpCategory;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.RequestType;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.lambda.LambdaClient;
import software.amazon.awssdk.services.lambda.model.InvocationType;
import software.amazon.awssdk.services.lambda.model.InvokeRequest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Request #94, row 5: the steward alert payload and when it is (not) sent. */
class NotificationLambdaVolunteerNotFoundTest {

    private final LambdaClient lambdaClient = mock(LambdaClient.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    private NotificationLambdaServiceImpl service(String functionName, List<String> stewards) {
        NotificationLambdaServiceImpl service = new NotificationLambdaServiceImpl(lambdaClient, objectMapper);
        ReflectionTestUtils.setField(service, "volunteerNotFoundLambdaName", functionName);
        ReflectionTestUtils.setField(service, "stewardUserIds", stewards);
        return service;
    }

    private static Request request() {
        Request request = new Request();
        request.setRequestId("REQ-1");
        request.setCreatorId("SID-CREATOR");
        request.setRequestSubject("Need a ride");
        request.setRequestDescription("Lift to the clinic at 12 Elm Street");
        RequestType type = new RequestType();
        type.setRequestTypeId(0);
        type.setType("IN_PERSON");
        request.setRequestType(type);
        HelpCategory category = new HelpCategory();
        category.setCatId("CAT-1");
        request.setHelpCategory(category);
        return request;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> sentPayload() throws Exception {
        ArgumentCaptor<InvokeRequest> captor = ArgumentCaptor.forClass(InvokeRequest.class);
        verify(lambdaClient).invoke(captor.capture());
        assertEquals("steward-alert-fn", captor.getValue().functionName());
        assertEquals(InvocationType.EVENT, captor.getValue().invocationType());
        return objectMapper.readValue(captor.getValue().payload().asUtf8String(), Map.class);
    }

    @Test
    void stewardAlertCarriesIdsAndCategoryOnly() throws Exception {
        assertTrue(service("steward-alert-fn", List.of("SID-STEWARD")).notifyVolunteerNotFound(request(), false));

        Map<String, Object> payload = sentPayload();
        assertEquals("VOLUNTEER_NOT_FOUND", payload.get("eventType"));
        assertEquals("REQ-1:VOLUNTEER_NOT_FOUND", payload.get("idempotencyKey"));
        assertEquals("IN_PERSON", payload.get("requestType"));
        assertFalse(payload.containsKey("requestTypeId"));
        assertEquals("REQ-1", payload.get("requestId"));
        assertEquals(List.of("SID-STEWARD"), payload.get("stewardUserIds"));
        assertEquals("CAT-1", payload.get("helpCategoryId"));
        assertEquals(false, payload.get("notifyRequester"));
        assertFalse(payload.containsKey("requesterId"));
        String all = payload.toString();
        assertFalse(all.contains("Elm Street"), all);
        assertFalse(all.contains("clinic"), all);
    }

    @Test
    void notifyRequesterAddsTheRequesterId() throws Exception {
        service("steward-alert-fn", List.of("SID-STEWARD")).notifyVolunteerNotFound(request(), true);

        Map<String, Object> payload = sentPayload();
        assertEquals(true, payload.get("notifyRequester"));
        assertEquals("SID-CREATOR", payload.get("requesterId"));
    }

    @Test
    void notConfiguredSendsNothingAndSaysSo() {
        assertFalse(service("", List.of("SID-STEWARD")).notifyVolunteerNotFound(request(), false));
        assertFalse(service("steward-alert-fn", List.of(" ")).notifyVolunteerNotFound(request(), false));
        assertFalse(service("steward-alert-fn", null).notifyVolunteerNotFound(request(), false));

        verifyNoInteractions(lambdaClient);
    }

    /** A Lambda failure is thrown so the workflow step can retry it; the status change is a separate step. */
    @Test
    void lambdaFailureIsThrownForTheWorkflowToRetry() {
        when(lambdaClient.invoke(any(InvokeRequest.class))).thenThrow(new RuntimeException("boom"));

        assertThrows(RuntimeException.class,
                () -> service("steward-alert-fn", List.of("SID-STEWARD")).notifyVolunteerNotFound(request(), false));
    }
}
