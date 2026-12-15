package org.sfa.request.service.impl;

import lombok.RequiredArgsConstructor;
import org.sfa.request.dto.notification.NotificationEvent;
import org.sfa.request.dto.notification.NotificationEventType;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.service.api.NotificationDispatchService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Workflow notification used by Part 3 steps S8 and S11. When the caller passes a
 * task token, it is stored so a later API call can resume the wait. Step S6
 * ("Work Started") is sent by {@code WorkStartedNotificationServiceImpl}.
 */
@Service
@RequiredArgsConstructor
public class SendWorkflowNotificationService {

    private final NotificationDispatchService notificationDispatchService;
    private final WorkflowTaskTokenService workflowTaskTokenService;

    @Transactional
    public void send(String requestId,
                     String eventType,
                     List<NotificationRecipient> recipients,
                     String taskToken) {
        if (!StringUtils.hasText(requestId)) {
            throw new InvalidRequestException("requestId is required");
        }
        if (recipients == null || recipients.isEmpty()) {
            throw new InvalidRequestException("At least one notification recipient is required");
        }
        NotificationEventType type = parse(eventType);
        notificationDispatchService.dispatch(NotificationEvent.builder()
                .eventType(type)
                .requestId(requestId)
                .recipients(recipients)
                .locale(Locale.ENGLISH)
                .subject(subject(type))
                .body(body(type, requestId))
                .createdAt(ZonedDateTime.now())
                .build());

        if (StringUtils.hasText(taskToken)) {
            workflowTaskTokenService.replaceOpenToken(
                    requestId, WorkflowTaskTokenService.REASSIGNMENT_DECISION, taskToken);
        }
    }

    private static NotificationEventType parse(String eventType) {
        if (!StringUtils.hasText(eventType)) {
            throw new InvalidRequestException("eventType is required");
        }
        NotificationEventType type;
        try {
            type = NotificationEventType.valueOf(eventType);
        } catch (IllegalArgumentException ex) {
            throw new InvalidRequestException("Unknown notification event type: " + eventType);
        }
        if (type != NotificationEventType.REASSIGNMENT_REQUESTED && type != NotificationEventType.REQUEST_CANCELLED) {
            throw new InvalidRequestException("Unsupported workflow notification event type: " + eventType);
        }
        return type;
    }

    private static String subject(NotificationEventType type) {
        return type == NotificationEventType.REASSIGNMENT_REQUESTED
                ? "Help request needs a reassignment decision"
                : "Help request cancelled";
    }

    private static String body(NotificationEventType type, String requestId) {
        return type == NotificationEventType.REASSIGNMENT_REQUESTED
                ? "Verification failed for request " + requestId + ". An admin decision is required."
                : "Request " + requestId + " has been cancelled.";
    }
}
