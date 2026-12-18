package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.fasterxml.jackson.core.type.TypeReference;
import org.sfa.request.config.ObjectMapperConfig;
import org.sfa.request.config.SpringContext;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.service.impl.SendWorkflowNotificationService;

import java.util.List;
import java.util.Map;

/**
 * Step Functions task for Part 3 steps S8 and S11.
 * Input: {@code requestId}, {@code eventType}, {@code recipients}, optional {@code taskToken}.
 * S8 passes {@code taskToken} because that state waits for an admin.
 */
public class SendWorkflowNotificationHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private final SendWorkflowNotificationService sendWorkflowNotificationService;

    public SendWorkflowNotificationHandler() {
        this(SpringContext.getContext().getBean(SendWorkflowNotificationService.class));
    }

    SendWorkflowNotificationHandler(SendWorkflowNotificationService sendWorkflowNotificationService) {
        this.sendWorkflowNotificationService = sendWorkflowNotificationService;
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> input, Context context) {
        if (input == null) {
            throw new IllegalArgumentException("Input is required");
        }
        List<NotificationRecipient> recipients = ObjectMapperConfig.getObjectMapper().convertValue(
                input.get("recipients"), new TypeReference<List<NotificationRecipient>>() {});
        sendWorkflowNotificationService.send(
                UpdateRequestStatusHandler.text(input, "requestId"),
                UpdateRequestStatusHandler.text(input, "eventType"),
                recipients,
                UpdateRequestStatusHandler.text(input, "taskToken"));
        return Map.of("sent", true);
    }
}