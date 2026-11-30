package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import org.sfa.request.requesthandler.BaseRequestHandler;
import org.sfa.request.constant.SaayamStatusCode;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.exception.handler.LambdaExceptionHandler;
import org.sfa.request.dto.DeleteRequestDTO;
import org.sfa.request.response.SaayamResponse;
import org.sfa.request.service.api.RequestService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;

import java.util.Locale;

/**
 * ClassName: DeleteRequestHandler
 * Package: org.sfa.request.requesthandler
 * Description:
 *
 * @author Fan Peng
 * Create 2024/6/19 16:52
 * @version 1.0
 */
@Slf4j
public class DeleteRequestHandler extends BaseRequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private static final RequestService requestService = context.getBean(RequestService.class);

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent requestEvent, Context lambdaContext) {
        try {
            if ("OPTIONS".equalsIgnoreCase(requestEvent.getHttpMethod())) {
                return new APIGatewayProxyResponseEvent()
                        .withStatusCode(200)
                        .withHeaders(getCorsHeaders())
                        .withBody("");
            }

            DeleteRequestDTO deleteRequest =
                    objectMapper.readValue(requestEvent.getBody(), DeleteRequestDTO.class);

            if (deleteRequest.getRequestId() == null || deleteRequest.getRequestId().isBlank()) {
                log.warn("Missing requestId in request body.");
                return createErrorResponse(HttpStatus.BAD_REQUEST.value(), SaayamStatusCode.BAD_REQUEST,
                        "Missing 'requestId' in request body");
            }
            if (deleteRequest.getCreatorId() == null || deleteRequest.getCreatorId().isBlank()) {
                log.warn("Missing creatorId in request body.");
                return createErrorResponse(HttpStatus.BAD_REQUEST.value(), SaayamStatusCode.BAD_REQUEST,
                        "Missing 'creatorId' in request body");
            }
            if (deleteRequest.getDeletionReason() == null || deleteRequest.getDeletionReason().isBlank()) {
                log.warn("Missing deletionReason in request body.");
                return createErrorResponse(HttpStatus.BAD_REQUEST.value(), SaayamStatusCode.BAD_REQUEST,
                        "Missing 'deletionReason' in request body");
            }

            String creatorId = deleteRequest.getCreatorId();
            String requestId = deleteRequest.getRequestId();
            String deletionReason = deleteRequest.getDeletionReason();

            Locale locale = getLocaleFromRequest(requestEvent);

            log.info("Attempting to delete request: {} for creator: {}", requestId, creatorId);
            SaayamResponse<Void> result = requestService.deleteRequest(creatorId, requestId, deletionReason, locale);

            log.info("Delete operation result: {}", result);
            // createResponse attaches the CORS headers. Building the response by hand here
            // returns a 200 with no Access-Control-Allow-Origin, which the browser blocks
            // after the delete has already succeeded.
            return createResponse(result.getStatusCode(), result);
        } catch (ConflictException e) {
            log.warn("Conflict in DeleteRequestHandler: ", e);
            return createErrorResponse(HttpStatus.CONFLICT.value(), SaayamStatusCode.REQUEST_CONFLICT, e.getMessage());
        } catch (NotFoundException e) {
            log.warn("Request not found in DeleteRequestHandler: ", e);
            return createErrorResponse(HttpStatus.NOT_FOUND.value(), SaayamStatusCode.REQUEST_NOT_FOUND, e.getMessage());
        } catch (Exception e) {
            log.error("Error in DeleteRequestHandler: ", e);
            return LambdaExceptionHandler.handleException(e, lambdaContext, getLocaleFromRequest(requestEvent));
        }
    }
}