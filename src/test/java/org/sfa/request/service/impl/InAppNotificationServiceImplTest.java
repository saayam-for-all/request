package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sfa.request.dto.notification.NotificationChannel;
import org.sfa.request.dto.notification.NotificationEvent;
import org.sfa.request.dto.notification.NotificationEventType;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.model.entity.Notification;
import org.sfa.request.model.entity.NotificationChannelRef;
import org.sfa.request.model.entity.NotificationType;
import org.sfa.request.repository.NotificationChannelRepository;
import org.sfa.request.repository.NotificationRepository;
import org.sfa.request.repository.NotificationTypeRepository;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Request#88 row 12: alerts that volunteers can accept or deny. */
class InAppNotificationServiceImplTest {

    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final NotificationTypeRepository types = mock(NotificationTypeRepository.class);
    private final NotificationChannelRepository channels = mock(NotificationChannelRepository.class);
    private final InAppNotificationServiceImpl service =
            new InAppNotificationServiceImpl(notifications, types, channels);

    @Test
    void aNewRequestAlertWaitsForAnAnswer() {
        Notification saved = record(NotificationEventType.REQUEST_CREATED);

        assertEquals("REQ-1", saved.getRequestId());
        assertEquals("PENDING", saved.getActionStatus());
        assertEquals("VOL-1", saved.getUserId());
        assertEquals("New help request: Math help (REQ-1)", saved.getMessage());
    }

    @Test
    void otherAlertsHaveNoAcceptOrDeny() {
        Notification saved = record(NotificationEventType.REQUEST_CANCELLED);

        assertEquals("REQ-1", saved.getRequestId());
        assertNull(saved.getActionStatus());
    }

    @Test
    void aMissingAlertTypeFailsClearly() {
        when(types.findByTypeName(any())).thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class, () -> service.record(
                event(NotificationEventType.REQUEST_CREATED), recipient()));
    }

    private Notification record(NotificationEventType type) {
        when(types.findByTypeName(type.name())).thenReturn(Optional.of(new NotificationType(7, type.name(), null)));
        when(channels.findByChannelName("IN_APP"))
                .thenReturn(Optional.of(new NotificationChannelRef(1, "IN_APP", null)));

        service.record(event(type), recipient());

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).save(saved.capture());
        return saved.getValue();
    }

    private static NotificationEvent event(NotificationEventType type) {
        return NotificationEvent.builder().eventType(type).requestId("REQ-1").subject("Math help").build();
    }

    private static NotificationRecipient recipient() {
        return new NotificationRecipient("VOL-1", NotificationChannel.IN_APP, null);
    }
}
