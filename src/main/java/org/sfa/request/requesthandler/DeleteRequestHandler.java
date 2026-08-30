package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import lombok.extern.slf4j.Slf4j;
import org.sfa.request.constant.SaayamStatusCode;
import org.sfa.request.dto.DeleteRequestDTO;
import org.sfa.request.exception.handler.LambdaExceptionHandler;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.response.SaayamResponse;
import org.sfa.request.service.api.RequestService;
import org.springframework.http.HttpStatus;

import java.util.Locale;

/**
 * ClassName: DeleteRequestHandler
 * Package: org.sfa.request.requesthandler
 * Description:
 *
 * Lambda proxy handler backing the deleteRequest function. requestId, requesterId
 * and deletionReason are read from the JSON request body (DeleteRequestDTO); this
 * integration passes no path parameters. The request row is retained - the service
 * marks it DELETED and stores the reason. Only the owning requester can delete a
 * request; anybody else gets 404.
 *
 * @version 2.0
 */
@Slf4j
public class DeleteRequestHandler extends BaseRequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private RequestService requestService;

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent requestEvent, Context lambdaContext) {
        try {
            if (requestService == null) {
                requestService = context.getBean(RequestService.class);
            }

            if ("OPTIONS".equalsIgnoreCase(requestEvent.getHttpMethod())) {
                return new APIGatewayProxyResponseEvent()
                        .withStatusCode(200)
                        .withHeaders(getCorsHeaders())
                        .withBody("");
            }

            log.info("Received delete request event: {}", requestEvent);

            DeleteRequestDTO deleteRequest =
                    objectMapper.readValue(requestEvent.getBody(), DeleteRequestDTO.class);

            if (deleteRequest.getRequestId() == null || deleteRequest.getRequestId().isBlank()) {
                log.warn("Missing requestId in request body.");
                return createErrorResponse(HttpStatus.BAD_REQUEST.value(), SaayamStatusCode.BAD_REQUEST,
                        "Missing 'requestId' in request body");
            }
            if (deleteRequest.getRequesterId() == null || deleteRequest.getRequesterId().isBlank()) {
                log.warn("Missing requesterId in request body.");
                return createErrorResponse(HttpStatus.BAD_REQUEST.value(), SaayamStatusCode.BAD_REQUEST,
                        "Missing 'requesterId' in request body");
            }
            if (deleteRequest.getDeletionReason() == null || deleteRequest.getDeletionReason().isBlank()) {
                log.warn("Missing deletionReason in request body.");
                return createErrorResponse(HttpStatus.BAD_REQUEST.value(), SaayamStatusCode.BAD_REQUEST,
                        "Missing 'deletionReason' in request body");
            }

            Locale locale = getLocaleFromRequest(requestEvent);

            log.info("Deleting request {} for requester {} (reason: {})",
                    deleteRequest.getRequestId(), deleteRequest.getRequesterId(),
                    deleteRequest.getDeletionReason());
            SaayamResponse<Void> response = requestService.deleteRequest(
                    deleteRequest.getRequesterId(), deleteRequest.getRequestId(),
                    deleteRequest.getDeletionReason(), locale);

            log.info("Delete request result: {}", response);
            return createResponse(HttpStatus.OK.value(), response);

        } catch (ConflictException e) {
            log.warn("Conflict in DeleteRequestHandler: ", e);
            return createErrorResponse(HttpStatus.CONFLICT.value(), SaayamStatusCode.REQUEST_CONFLICT, e.getMessage());
        } catch (NotFoundException e) {
            log.warn("Request not found in DeleteRequestHandler: ", e);
            return createErrorResponse(HttpStatus.NOT_FOUND.value(), SaayamStatusCode.REQUEST_NOT_FOUND, e.getMessage());
        } catch (InvalidRequestException e) {
            log.warn("Invalid delete request: ", e);
            return createErrorResponse(HttpStatus.BAD_REQUEST.value(), SaayamStatusCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            log.error("Error in DeleteRequestHandler: ", e);
            return LambdaExceptionHandler.handleException(e, lambdaContext, getLocaleFromRequest(requestEvent));
        }
    }
}
