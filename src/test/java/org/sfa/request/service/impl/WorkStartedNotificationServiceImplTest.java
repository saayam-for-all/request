package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sfa.request.dto.WorkStartedNotificationResultDTO;
import org.sfa.request.dto.notification.NotificationChannel;
import org.sfa.request.dto.notification.NotificationEvent;
import org.sfa.request.dto.notification.NotificationEventType;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.exception.types.WorkStartedNotificationFailedException;
import org.sfa.request.model.enums.OtpParty;
import org.sfa.request.repository.UserContactRepository;
import org.sfa.request.repository.projection.UserContactRow;
import org.sfa.request.service.api.EmailNotificationService;
import org.sfa.request.service.api.SnsNotificationService;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WorkStartedNotificationServiceImplTest {

    private static final String REQUEST_ID = "REQ-1";
    private static final String REQUESTER_ID = "SID-REQUESTER";
    private static final String LEAD_ID = "SID-LEAD";

    private final UserContactRepository contacts = mock(UserContactRepository.class);
    private final SnsNotificationService sns = mock(SnsNotificationService.class);
    private final EmailNotificationService email = mock(EmailNotificationService.class);
    private final WorkStartedNotificationServiceImpl service =
            new WorkStartedNotificationServiceImpl(contacts, sns, email);

    @Test
    void notifiesBothPartiesOnEveryChannelTheyHave() {
        givenContact(REQUESTER_ID, "+15550000001", "requester@example.org");
        givenContact(LEAD_ID, "+15550000002", "lead@example.org");

        WorkStartedNotificationResultDTO result = service.notifyWorkStarted(REQUEST_ID, REQUESTER_ID, LEAD_ID);

        assertTrue(result.isRequesterNotified());
        assertTrue(result.isLeadVolunteerNotified());
        assertEquals(REQUEST_ID, result.getRequestId());

        ArgumentCaptor<NotificationEvent> smsEvents = ArgumentCaptor.forClass(NotificationEvent.class);
        ArgumentCaptor<NotificationRecipient> smsTo = ArgumentCaptor.forClass(NotificationRecipient.class);
        verify(sns, times(2)).sendSms(smsEvents.capture(), smsTo.capture());
        assertEquals(List.of(REQUESTER_ID, LEAD_ID),
                smsTo.getAllValues().stream().map(NotificationRecipient::getUserId).toList());
        assertEquals(NotificationChannel.SMS, smsTo.getAllValues().get(0).getChannel());
        assertEquals("+15550000001", smsTo.getAllValues().get(0).getTargetAddress());

        NotificationEvent toRequester = smsEvents.getAllValues().get(0);
        NotificationEvent toVolunteer = smsEvents.getAllValues().get(1);
        assertEquals(NotificationEventType.WORK_STARTED, toRequester.getEventType());
        assertEquals(REQUEST_ID, toRequester.getRequestId());
        assertTrue(toRequester.getBody().contains("your volunteer"));
        assertTrue(toVolunteer.getBody().contains("the person you are helping"));

        verify(email).sendEmail(any(), argThat(r -> REQUESTER_ID.equals(r.getUserId())
                && "requester@example.org".equals(r.getTargetAddress())));
        verify(email).sendEmail(any(), argThat(r -> LEAD_ID.equals(r.getUserId())
                && "lead@example.org".equals(r.getTargetAddress())));
    }

    @Test
    void usesOnlyTheChannelsEachPartyHas() {
        givenContact(REQUESTER_ID, "+15550000001", null);
        givenContact(LEAD_ID, null, "lead@example.org");

        WorkStartedNotificationResultDTO result = service.notifyWorkStarted(REQUEST_ID, REQUESTER_ID, LEAD_ID);

        assertTrue(result.isRequesterNotified());
        assertTrue(result.isLeadVolunteerNotified());
        verify(sns).sendSms(any(), argThat(r -> REQUESTER_ID.equals(r.getUserId())));
        verify(email).sendEmail(any(), argThat(r -> LEAD_ID.equals(r.getUserId())));
        verifyNoMoreInteractions(sns, email);
    }

    @Test
    void partyWithoutContactDetailsIsSkippedNotFailed() {
        when(contacts.findContactByUserId(REQUESTER_ID)).thenReturn(Optional.empty());
        givenContact(LEAD_ID, "+15550000002", null);

        WorkStartedNotificationResultDTO result = service.notifyWorkStarted(REQUEST_ID, REQUESTER_ID, LEAD_ID);

        assertFalse(result.isRequesterNotified());
        assertTrue(result.isLeadVolunteerNotified());
    }

    @Test
    void partyWithBlankPhoneAndEmailIsSkipped() {
        givenContact(REQUESTER_ID, "+15550000001", null);
        givenContact(LEAD_ID, " ", "");

        WorkStartedNotificationResultDTO result = service.notifyWorkStarted(REQUEST_ID, REQUESTER_ID, LEAD_ID);

        assertTrue(result.isRequesterNotified());
        assertFalse(result.isLeadVolunteerNotified());
        verify(sns, times(1)).sendSms(any(), any());
        verifyNoInteractions(email);
    }

    @Test
    void nobodyReachableDoesNotFailBecauseRetryingWouldNotHelp() {
        when(contacts.findContactByUserId(any())).thenReturn(Optional.empty());

        WorkStartedNotificationResultDTO result = service.notifyWorkStarted(REQUEST_ID, REQUESTER_ID, LEAD_ID);

        assertFalse(result.isRequesterNotified());
        assertFalse(result.isLeadVolunteerNotified());
        verifyNoInteractions(sns, email);
    }

    @Test
    void oneFailedChannelIsFineIfAnotherDelivers() {
        givenContact(REQUESTER_ID, "+15550000001", "requester@example.org");
        givenContact(LEAD_ID, "+15550000002", null);
        doThrow(new RuntimeException("SNS down"))
                .when(sns).sendSms(any(), argThat(r -> REQUESTER_ID.equals(r.getUserId())));

        WorkStartedNotificationResultDTO result = service.notifyWorkStarted(REQUEST_ID, REQUESTER_ID, LEAD_ID);

        assertTrue(result.isRequesterNotified(), "email still delivered");
        assertTrue(result.isLeadVolunteerNotified());
    }

    @Test
    void onePartyFailingCompletelyIsReportedButDoesNotFailTheStep() {
        givenContact(REQUESTER_ID, "+15550000001", null);
        givenContact(LEAD_ID, "+15550000002", null);
        doThrow(new RuntimeException("SNS down"))
                .when(sns).sendSms(any(), argThat(r -> LEAD_ID.equals(r.getUserId())));

        WorkStartedNotificationResultDTO result = service.notifyWorkStarted(REQUEST_ID, REQUESTER_ID, LEAD_ID);

        assertTrue(result.isRequesterNotified());
        assertFalse(result.isLeadVolunteerNotified());
    }

    @Test
    void everyAttemptedSendFailingIsRetryable() {
        givenContact(REQUESTER_ID, "+15550000001", "requester@example.org");
        givenContact(LEAD_ID, "+15550000002", null);
        RuntimeException snsDown = new RuntimeException("SNS down");
        doThrow(snsDown).when(sns).sendSms(any(), any());
        doThrow(new RuntimeException("SES down")).when(email).sendEmail(any(), any());

        WorkStartedNotificationFailedException e = assertThrows(WorkStartedNotificationFailedException.class,
                () -> service.notifyWorkStarted(REQUEST_ID, REQUESTER_ID, LEAD_ID));

        assertNotNull(e.getCause());
        assertTrue(e.getMessage().contains(REQUEST_ID));
    }

    @Test
    void missingFieldsAreRejectedBeforeAnySend() {
        assertThrows(IllegalArgumentException.class, () -> service.notifyWorkStarted(" ", REQUESTER_ID, LEAD_ID));
        assertThrows(IllegalArgumentException.class, () -> service.notifyWorkStarted(REQUEST_ID, null, LEAD_ID));
        assertThrows(IllegalArgumentException.class, () -> service.notifyWorkStarted(REQUEST_ID, REQUESTER_ID, ""));
        verifyNoInteractions(contacts, sns, email);
    }

    @Test
    void wordingDependsOnTheRecipient() {
        String toRequester = WorkStartedNotificationServiceImpl.messageBody(OtpParty.REQUESTER, REQUEST_ID);
        String toVolunteer = WorkStartedNotificationServiceImpl.messageBody(OtpParty.LEAD_VOLUNTEER, REQUEST_ID);

        assertTrue(toRequester.contains("your volunteer"));
        assertTrue(toRequester.contains(REQUEST_ID));
        assertTrue(toVolunteer.contains("the person you are helping"));
        assertTrue(toVolunteer.contains(REQUEST_ID));
    }

    private void givenContact(String userId, String phone, String emailAddress) {
        UserContactRow row = new UserContactRow() {
            public String getUserId() { return userId; }
            public String getEmailAddress() { return emailAddress; }
            public String getPhoneNumber() { return phone; }
        };
        when(contacts.findContactByUserId(userId)).thenReturn(Optional.of(row));
    }
}
