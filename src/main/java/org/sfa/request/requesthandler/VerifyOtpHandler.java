package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.sfa.request.config.ObjectMapperConfig;
import org.sfa.request.config.SpringContext;
import org.sfa.request.dto.OtpSubmissionResultDTO;
import org.sfa.request.service.api.OtpVerificationService;

import java.util.HashMap;
import java.util.Map;

/**
 * API Gateway Lambda for submitting a verification code (Part 3, steps S3–S5, issue #95).
 *
 * <p>Suggested route: {@code POST /requests/{requestId}/otp/verify} with body
 * {@code {"userId": "...", "code": "123456"}}. The requester submits the code the lead
 * volunteer read to them, and vice versa.</p>
 *
 * <p>Responses: 200 with an {@link OtpSubmissionResultDTO} for every submission that was
 * checked (read {@code outcome}); 400 bad input; 403 not a party; 404 nothing pending;
 * 410 expired; 503 if the workflow could not be resumed (safe to submit again).</p>
 *
 * <p>{@code userId} is trusted as sent, like the existing request APIs. The request body
 * contains the code, so it is never logged.</p>
 */
@Slf4j
public class VerifyOtpHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final ObjectMapper objectMapper = ObjectMapperConfig.getObjectMapper();
    private OtpVerificationService otpVerificationService;

    /** Used by the Lambda runtime; the Spring context is created on first invocation. */
    public VerifyOtpHandler() {
    }

    /** Used by tests to supply the service directly. */
    VerifyOtpHandler(OtpVerificationService otpVerificationService) {
        this.otpVerificationService = otpVerificationService;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context lambdaContext) {
        String requestId = event == null || event.getPathParameters() == null
                ? null
                : event.getPathParameters().get("requestId");
        try {
            JsonNode body = parseBody(event);
            String userId = text(body, "userId");
            String code = text(body, "code");

            OtpSubmissionResultDTO result = getService().submit(requestId, userId, code);
            return response(result.getOutcome().getHttpStatus(), result);
        } catch (IllegalArgumentException e) {
            return error(400, e.getMessage());
        } catch (RuntimeException e) {
            log.error("OTP verification failed for request {}", requestId, e);
            return error(503, "Could not complete verification right now. Please try again.");
        }
    }

    private JsonNode parseBody(APIGatewayProxyRequestEvent event) {
        if (event == null || event.getBody() == null || event.getBody().isBlank()) {
            throw new IllegalArgumentException("Request body is required");
        }
        try {
            return objectMapper.readTree(event.getBody());
        } catch (JsonProcessingException e) {
            // Do not include the body or the parser message: both may contain the code.
            throw new IllegalArgumentException("Request body must be JSON");
        }
    }

    private static String text(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        return node == null || node.isNull() ? null : node.asText();
    }

    private APIGatewayProxyResponseEvent error(int status, String message) {
        Map<String, Object> body = new HashMap<>();
        body.put("message", message);
        return response(status, body);
    }

    private APIGatewayProxyResponseEvent response(int status, Object body) {
        try {
            return new APIGatewayProxyResponseEvent()
                    .withStatusCode(status)
                    .withHeaders(corsHeaders())
                    .withBody(objectMapper.writeValueAsString(body));
        } catch (JsonProcessingException e) {
            return new APIGatewayProxyResponseEvent()
                    .withStatusCode(500)
                    .withHeaders(corsHeaders())
                    .withBody("{\"message\":\"Internal error\"}");
        }
    }

    /** Same CORS headers as {@link BaseRequestHandler}. */
    private static Map<String, String> corsHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("Access-Control-Allow-Origin", "*");
        headers.put("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        headers.put("Access-Control-Allow-Headers", "Content-Type, Authorization, Accept-Language");
        headers.put("Access-Control-Allow-Credentials", "true");
        headers.put("Content-Type", "application/json");
        return headers;
    }

    private OtpVerificationService getService() {
        if (otpVerificationService == null) {
            otpVerificationService = SpringContext.getContext().getBean(OtpVerificationService.class);
        }
        return otpVerificationService;
    }
}
