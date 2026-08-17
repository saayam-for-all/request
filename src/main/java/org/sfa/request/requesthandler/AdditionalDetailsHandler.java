package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import org.sfa.request.constant.SaayamStatusCode;
import org.sfa.request.dto.RequestKeyDTO;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.exception.handler.LambdaExceptionHandler;
import org.sfa.request.response.SaayamResponse;
import org.sfa.request.service.api.RequestService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;

import java.util.Locale;
import java.util.Map;

/**
 * ClassName: AdditionalDetailsHandler
 * Package: org.sfa.request.requesthandler
 * Description:
 *
 * Lambda proxy handler backing the getAdditionalFields function. requestId is
 * read from the JSON request body (RequestKeyDTO); requesterId is not required
 * here. This integration passes no path parameters.
 *
 * @author Gaurav
 * Create 2026/07/06
 * @version 2.0
 */
@Slf4j
public class AdditionalDetailsHandler extends BaseRequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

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

            log.info("Received get additional fields event: {}", requestEvent);

            RequestKeyDTO requestKey = objectMapper.readValue(requestEvent.getBody(), RequestKeyDTO.class);

            if (requestKey.getRequestId() == null || requestKey.getRequestId().isBlank()) {
                log.warn("Missing requestId in request body.");
                return createErrorResponse(
                        HttpStatus.BAD_REQUEST.value(), SaayamStatusCode.BAD_REQUEST,
                        "Missing 'requestId' in request body");
            }

            Locale locale = getLocaleFromRequest(requestEvent);

            log.info("Fetching additional fields for request: {}", requestKey.getRequestId());
            SaayamResponse<Map<String, Object>> response =
                    requestService.getAdditionalFieldsByRequestId(requestKey.getRequestId(), locale);

            log.info("Get additional fields result: {}", response);
            return createResponse(HttpStatus.OK.value(), response);

        } catch (NotFoundException e) {
            log.warn("Request not found in AdditionalDetailsHandler: ", e);
            return createErrorResponse(HttpStatus.NOT_FOUND.value(), SaayamStatusCode.REQUEST_NOT_FOUND, e.getMessage());
        } catch (Exception e) {
            log.error("Error in AdditionalDetailsHandler: ", e);
            return LambdaExceptionHandler.handleException(e, lambdaContext, getLocaleFromRequest(requestEvent));
        }
    }
}
