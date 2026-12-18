package org.sfa.request.requesthandler;

import org.junit.jupiter.api.Test;
import org.sfa.request.dto.notification.NotificationChannel;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.service.impl.SendWorkflowNotificationService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class SendWorkflowNotificationHandlerTest {

    private final SendWorkflowNotificationService service = mock(SendWorkflowNotificationService.class);
    private final SendWorkflowNotificationHandler handler = new SendWorkflowNotificationHandler(service);

    @Test
    void convertsRecipientsAndPassesTheTaskToken() {
        Map<String, Object> result = handler.handleRequest(Map.of(
                "requestId", "REQ-1",
                "eventType", "REASSIGNMENT_REQUESTED",
                "taskToken", "token-1",
                "recipients", List.of(Map.of(
                        "userId", "ADMIN-1",
                        "channel", "EMAIL",
                        "targetAddress", "admin@example.org"))
        ), null);

        assertEquals(Map.of("sent", true), result);
        verify(service).send(eq("REQ-1"), eq("REASSIGNMENT_REQUESTED"), argThat(this::isSingleAdminEmail), eq("token-1"));
    }

    @Test
    void passesNoTokenWhenTheStateDoesNotWait() {
        handler.handleRequest(Map.of(
                "requestId", "REQ-1",
                "eventType", "REQUEST_CANCELLED",
                "recipients", List.of(Map.of(
                        "userId", "ADMIN-1",
                        "channel", "EMAIL",
                        "targetAddress", "admin@example.org"))
        ), null);

        verify(service).send(eq("REQ-1"), eq("REQUEST_CANCELLED"), argThat(this::isSingleAdminEmail), eq(null));
    }

    @Test
    void rejectsMissingInput() {
        assertThrows(IllegalArgumentException.class, () -> handler.handleRequest(null, null));
        verifyNoInteractions(service);
    }

    private boolean isSingleAdminEmail(List<NotificationRecipient> recipients) {
        if (recipients == null || recipients.size() != 1) {
            return false;
        }
        NotificationRecipient recipient = recipients.get(0);
        return "ADMIN-1".equals(recipient.getUserId())
                && recipient.getChannel() == NotificationChannel.EMAIL
                && "admin@example.org".equals(recipient.getTargetAddress());
    }
}
