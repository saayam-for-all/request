package org.sfa.request.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sfa.request.dto.notification.NotificationChannel;
import org.sfa.request.dto.notification.NotificationEvent;
import org.sfa.request.dto.notification.NotificationEventType;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.RequestStatus;
import org.sfa.request.model.enums.RequestStatusEnum;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.service.api.InAppNotificationService;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class VolunteerAlertServiceImplTest {

    private final RequestRepository requests = mock(RequestRepository.class);
    private final InAppNotificationService inApp = mock(InAppNotificationService.class);
    private final VolunteerAlertServiceImpl service = new VolunteerAlertServiceImpl(requests, inApp);

    @BeforeEach
    void setUp() {
        givenStatus(RequestStatusEnum.MATCHING_VOLUNTEER);
    }

    @Test
    void savesOneAlertPerVolunteer() {
        assertEquals(2, service.saveAlerts("REQ-1", List.of("VOL-1", "VOL-2")));

        NotificationEvent event = NotificationEvent.builder().eventType(NotificationEventType.REQUEST_CREATED)
                .requestId("REQ-1").requesterId("SID-1").subject("Math help").build();
        verify(inApp).record(event, new NotificationRecipient("VOL-1", NotificationChannel.IN_APP, null));
        verify(inApp).record(event, new NotificationRecipient("VOL-2", NotificationChannel.IN_APP, null));
    }

    @Test
    void aCancelledRequestAlertsNobody() {
        givenStatus(RequestStatusEnum.CANCELLED);

        assertThrows(ConflictException.class, () -> service.saveAlerts("REQ-1", List.of("VOL-1")));
        verifyNoInteractions(inApp);
    }

    private void givenStatus(RequestStatusEnum status) {
        RequestStatus requestStatus = new RequestStatus();
        requestStatus.setRequestStatusId(status.getId());
        when(requests.findById("REQ-1")).thenReturn(Optional.of(Request.builder()
                .requestId("REQ-1").creatorId("SID-1").requestSubject("Math help").requestStatus(requestStatus).build()));
    }
}
