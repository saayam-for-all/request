package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sfa.request.dto.notification.NotificationChannel;
import org.sfa.request.dto.notification.NotificationEvent;
import org.sfa.request.dto.notification.NotificationEventType;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.ses.SesClient;
import software.amazon.awssdk.services.ses.model.SendEmailRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class EmailNotificationServiceImplTest {

    private final SesClient ses = mock(SesClient.class);
    private final EmailNotificationServiceImpl service = new EmailNotificationServiceImpl(ses);
    private final NotificationEvent event = NotificationEvent.builder()
            .eventType(NotificationEventType.REQUEST_CREATED).requestId("REQ-1").subject("Math help").build();

    @Test
    void sendsOneEmailFromTheVerifiedSender() {
        ReflectionTestUtils.setField(service, "senderEmail", "noreply@example.org");

        service.sendEmail(event, new NotificationRecipient("VOL-1", NotificationChannel.EMAIL, "vol1@example.org"));

        ArgumentCaptor<SendEmailRequest> sent = ArgumentCaptor.forClass(SendEmailRequest.class);
        verify(ses).sendEmail(sent.capture());
        assertEquals("noreply@example.org", sent.getValue().source());
        assertEquals("vol1@example.org", sent.getValue().destination().toAddresses().get(0));
        assertEquals("Math help", sent.getValue().message().subject().data());
    }

    @Test
    void withoutASenderNothingIsSent() {
        ReflectionTestUtils.setField(service, "senderEmail", "");

        assertThrows(IllegalStateException.class, () -> service.sendEmail(event,
                new NotificationRecipient("VOL-1", NotificationChannel.EMAIL, "vol1@example.org")));
        verifyNoInteractions(ses);
    }
}
