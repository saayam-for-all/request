package org.sfa.request.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.sfa.request.dto.NearestVolunteerDto;
import org.sfa.request.dto.RequestDTO;
import org.sfa.request.model.entity.Request;
import org.sfa.request.service.api.NotificationLambdaService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.lambda.LambdaClient;
import software.amazon.awssdk.services.lambda.model.InvocationType;
import software.amazon.awssdk.services.lambda.model.InvokeRequest;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationLambdaServiceImpl implements NotificationLambdaService {

    private final LambdaClient lambdaClient;
    private final ObjectMapper objectMapper;

    @Value("${notifications.lambda.function-name:}")
    private String notificationLambdaName;

    /** Lambda that delivers the row 5 steward alert. Blank means "not set up yet". */
    @Value("${notifications.volunteer-not-found.function-name:}")
    private String volunteerNotFoundLambdaName;

    /** Who receives the row 5 alert. */
    @Value("${saayam.steward.user-ids:}")
    private List<String> stewardUserIds = List.of();

    @Override
    public void notifyNearbyVolunteers(Request savedRequest, RequestDTO requestDTO, List<NearestVolunteerDto> volunteers) {
        try {
            if (notificationLambdaName == null || notificationLambdaName.isBlank()) {
                return;
            }

            Map<String, Object> payload = new HashMap<>();
            payload.put("requestId", savedRequest.getRequestId());
            payload.put("requesterId", savedRequest.getCreatorId());
            payload.put("requestType", "IN_PERSON");
            payload.put("subject", savedRequest.getRequestSubject());
            payload.put("description", savedRequest.getRequestDescription());
            payload.put("latitude", requestDTO.getLatitude());
            payload.put("longitude", requestDTO.getLongitude());
            payload.put("volunteers", volunteers);

            String jsonPayload = objectMapper.writeValueAsString(payload);

            lambdaClient.invoke(InvokeRequest.builder()
                    .functionName(notificationLambdaName)
                    .invocationType(InvocationType.EVENT)
                    .payload(SdkBytes.fromUtf8String(jsonPayload))
                    .build());

        } catch (Exception ex) {
            // do not fail request creation if notification fails
        }
    }

    /**
     * The payload carries ids and the category only. It leaves out the description,
     * location and contact details: the steward looks those up in the admin view
     * rather than receiving them in a notification.
     *
     * <p>Errors are not caught here: the workflow step retries them. A retry can deliver
     * the same alert twice (for example when the first invoke reached Lambda but the
     * answer was lost), so the payload carries an {@code idempotencyKey} that the alert
     * Lambda can use to drop repeats.
     */
    @Override
    public boolean notifyVolunteerNotFound(Request request, boolean notifyRequester) {
        List<String> stewards = stewardUserIds == null ? List.of()
                : stewardUserIds.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).toList();
        if (volunteerNotFoundLambdaName == null || volunteerNotFoundLambdaName.isBlank() || stewards.isEmpty()) {
            // The status is already VOLUNTEER_NOT_FOUND, so the request can still be found
            // in the admin view. Logged as an error because nobody is told otherwise.
            log.error("Request {} needs steward review but the alert is not configured "
                            + "(notifications.volunteer-not-found.function-name / saayam.steward.user-ids)",
                    request.getRequestId());
            return false;
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("eventType", "VOLUNTEER_NOT_FOUND");
        payload.put("idempotencyKey", request.getRequestId() + ":VOLUNTEER_NOT_FOUND");
        payload.put("requestId", request.getRequestId());
        payload.put("stewardUserIds", stewards);
        payload.put("helpCategoryId",
                request.getHelpCategory() != null ? request.getHelpCategory().getCatId() : null);
        // The name, not the id: the type ids changed between branches (request#78).
        payload.put("requestType",
                request.getRequestType() != null ? request.getRequestType().getType() : null);
        payload.put("notifyRequester", notifyRequester);
        if (notifyRequester) {
            payload.put("requesterId", request.getCreatorId());
        }

        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Steward alert payload for request " + request.getRequestId()
                    + " could not be written", e);
        }
        lambdaClient.invoke(InvokeRequest.builder()
                .functionName(volunteerNotFoundLambdaName)
                .invocationType(InvocationType.EVENT)
                .payload(SdkBytes.fromUtf8String(json))
                .build());
        log.info("Steward alert for request {} handed to {}", request.getRequestId(), volunteerNotFoundLambdaName);
        return true;
    }
}
