package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.sfa.request.dto.notification.NotificationChannel;
import org.sfa.request.dto.notification.NotificationEvent;
import org.sfa.request.dto.notification.NotificationEventType;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.service.api.NotificationDispatchService;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class SendWorkflowNotificationServiceTest {

    private final NotificationDispatchService notificationDispatchService = mock(NotificationDispatchService.class);
    private final WorkflowTaskTokenService workflowTaskTokenService = mock(WorkflowTaskTokenService.class);
    private final SendWorkflowNotificationService service =
            new SendWorkflowNotificationService(notificationDispatchService, workflowTaskTokenService);

    private final NotificationRecipient party =
            new NotificationRecipient("SID-1", NotificationChannel.EMAIL, "a@b.c");

    @Test
    void dispatchesCancellationWithoutStoringAToken() {
        service.send("REQ-1", "REQUEST_CANCELLED", List.of(party), null);

        verify(notificationDispatchService).dispatch(argThat(event ->
                event.getEventType() == NotificationEventType.REQUEST_CANCELLED && "REQ-1".equals(event.getRequestId())));
        verify(workflowTaskTokenService, never()).replaceOpenToken(any(), any(), any());
    }

    @Test
    void storesTheTaskTokenForAnAdminWait() {
        NotificationRecipient admin = new NotificationRecipient("ADMIN-1", NotificationChannel.EMAIL, "admin@b.c");

        service.send("REQ-1", "REASSIGNMENT_REQUESTED", List.of(admin), "token-1");

        verify(notificationDispatchService).dispatch(argThat(event ->
                event.getEventType() == NotificationEventType.REASSIGNMENT_REQUESTED));
        verify(workflowTaskTokenService).replaceOpenToken(
                "REQ-1", WorkflowTaskTokenService.REASSIGNMENT_DECISION, "token-1");
    }

    @Test
    void rejectsAnEmptyRecipientList() {
        assertThrows(InvalidRequestException.class,
                () -> service.send("REQ-1", "REQUEST_CANCELLED", List.of(), null));
        verify(notificationDispatchService, never()).dispatch(any(NotificationEvent.class));
    }

    @Test
    void rejectsAnUnknownEventType() {
        assertThrows(InvalidRequestException.class,
                () -> service.send("REQ-1", "NOT_AN_EVENT", List.of(party), null));
        verify(notificationDispatchService, never()).dispatch(any(NotificationEvent.class));
    }

    @Test
    void rejectsWorkStartedBecauseStepS6HasItsOwnLambda() {
        assertThrows(InvalidRequestException.class,
                () -> service.send("REQ-1", "WORK_STARTED", List.of(party), null));
        verify(notificationDispatchService, never()).dispatch(any(NotificationEvent.class));
    }
}
