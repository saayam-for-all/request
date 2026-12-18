package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.extern.slf4j.Slf4j;
import org.sfa.request.config.ObjectMapperConfig;
import org.sfa.request.config.SpringContext;
import org.sfa.request.constant.SaayamStatusCode;
import org.sfa.request.exception.handler.LambdaExceptionHandler;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.response.SaayamResponse;
import org.sfa.request.service.impl.SubmitReassignmentDecisionService;

import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * API Gateway entry for Part 3 step S9. An admin submits
 * {@code {requestId, adminId, approved}} and the waiting state resumes.
 */
@Slf4j
public class SubmitReassignmentDecisionHandler
        implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final SubmitReassignmentDecisionService submitReassignmentDecisionService;
    private final BiFunction<Exception, Context, APIGatewayProxyResponseEvent> errorResponder;

    public SubmitReassignmentDecisionHandler() {
        this(SpringContext.getContext().getBean(SubmitReassignmentDecisionService.class),
                (ex, context) -> LambdaExceptionHandler.handleException(ex, context, Locale.ENGLISH));
    }

    /** {@code errorResponder} is injectable because {@link LambdaExceptionHandler} needs a Spring context. */
    SubmitReassignmentDecisionHandler(SubmitReassignmentDecisionService submitReassignmentDecisionService,
                                      BiFunction<Exception, Context, APIGatewayProxyResponseEvent> errorResponder) {
        this.submitReassignmentDecisionService = submitReassignmentDecisionService;
        this.errorResponder = errorResponder;
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        try {
            Map<String, Object> body = parseBody(event);
            if (!(body.get("approved") instanceof Boolean approved)) {
                throw new InvalidRequestException("approved must be true or false");
            }
            submitReassignmentDecisionService.submit(
                    UpdateRequestStatusHandler.text(body, "requestId"),
                    UpdateRequestStatusHandler.text(body, "adminId"),
                    approved);
            String responseBody = ObjectMapperConfig.getObjectMapper().writeValueAsString(
                    SaayamResponse.success(SaayamStatusCode.SUCCESS, "Reassignment decision recorded", Map.of("approved", approved)));
            return new APIGatewayProxyResponseEvent().withStatusCode(200).withBody(responseBody);
        } catch (Exception ex) {
            log.error("Reassignment decision failed", ex);
            return errorResponder.apply(ex, context);
        }
    }

    private static Map<String, Object> parseBody(APIGatewayProxyRequestEvent event) {
        if (event == null || event.getBody() == null || event.getBody().isBlank()) {
            throw new InvalidRequestException("Request body is required");
        }
        Map<String, Object> body;
        try {
            body = ObjectMapperConfig.getObjectMapper().readValue(
                    event.getBody(), new TypeReference<Map<String, Object>>() {});
        } catch (JsonProcessingException ex) {
            throw new InvalidRequestException("Request body must be a JSON object");
        }
        if (body == null) {
            throw new InvalidRequestException("Request body must be a JSON object");
        }
        return body;
    }
}
