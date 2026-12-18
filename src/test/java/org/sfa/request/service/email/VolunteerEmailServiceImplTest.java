package org.sfa.request.service.email;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sfa.request.dto.notification.NotificationEvent;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.model.entity.HelpCategory;
import org.sfa.request.model.entity.Request;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.repository.VolunteerMatchRepository;
import org.sfa.request.repository.projection.MatchedVolunteerRow;
import org.sfa.request.service.api.EmailNotificationService;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class VolunteerEmailServiceImplTest {

    private final RequestRepository requests = mock(RequestRepository.class);
    private final VolunteerMatchRepository contacts = mock(VolunteerMatchRepository.class);
    private final EmailNotificationService ses = mock(EmailNotificationService.class);
    private final VolunteerEmailFailureHandler failures = mock(VolunteerEmailFailureHandler.class);
    private final List<String> ids = List.of("VOL-1", "VOL-2", "VOL-3");

    private VolunteerEmailServiceImpl service(boolean enabled, String sender, VolunteerEmailPolicy policy) {
        when(requests.findById("REQ-1")).thenReturn(Optional.of(Request.builder().requestId("REQ-1")
                .creatorId("SID-1").requestSubject("Math help")
                .helpCategory(HelpCategory.builder().catId("4.3.1").catName("Math").build()).build()));
        when(contacts.findContactsByUserIds(ids)).thenReturn(List.of(
                row("VOL-1", "vol1@example.org"), row("VOL-2", null), row("VOL-3", "vol3@example.org")));
        return new VolunteerEmailServiceImpl(requests, contacts, ses, policy,
                new VolunteerEmailDefaults.PlainText(), failures, enabled, sender);
    }

    private VolunteerEmailServiceImpl service(boolean enabled, String sender) {
        return service(enabled, sender, new VolunteerEmailDefaults.HasEmailAddress());
    }

    @Test
    void offByDefaultSendsNothing() {
        assertEquals(0, service(false, "noreply@example.org").sendEmails("REQ-1", ids));
        verifyNoInteractions(ses, contacts);
    }

    @Test
    void switchedOnWithoutASenderSendsNothing() {
        assertEquals(0, service(true, "").sendEmails("REQ-1", ids));
        verifyNoInteractions(ses);
    }

    @Test
    void emailsEveryoneWithAnAddress() {
        assertEquals(2, service(true, "noreply@example.org").sendEmails("REQ-1", ids));

        ArgumentCaptor<NotificationEvent> event = ArgumentCaptor.forClass(NotificationEvent.class);
        verify(ses).sendEmail(event.capture(), eq(new NotificationRecipient("VOL-1",
                org.sfa.request.dto.notification.NotificationChannel.EMAIL, "vol1@example.org")));
        assertEquals("New help request: Math help", event.getValue().getSubject());
        assertTrue(event.getValue().getBody().contains("Category: Math"));
        assertTrue(event.getValue().getBody().contains("Request ID: REQ-1"));
        verify(ses, never()).sendEmail(any(), argThat(r -> r.getUserId().equals("VOL-2")));
    }

    /** Row 17's rule from the call with Rao: skip the bad address, keep going. */
    @Test
    void oneFailedEmailDoesNotStopTheOthers() {
        VolunteerEmailServiceImpl service = service(true, "noreply@example.org");
        doThrow(new IllegalArgumentException("bad address"))
                .when(ses).sendEmail(any(), argThat(r -> r.getUserId().equals("VOL-1")));

        assertEquals(1, service.sendEmails("REQ-1", ids));
        verify(failures).onFailure(eq("REQ-1"), argThat(v -> v.getUserId().equals("VOL-1")), any());
        verify(ses).sendEmail(any(), argThat(r -> r.getUserId().equals("VOL-3")));
    }

    /** Row 22 plugs in here: a different policy changes who is emailed, without touching this class. */
    @Test
    void thePolicyDecidesWhoIsEmailed() {
        VolunteerEmailServiceImpl service = service(true, "noreply@example.org",
                (volunteer, request) -> volunteer.getUserId().equals("VOL-3"));

        assertEquals(1, service.sendEmails("REQ-1", ids));
        verify(ses).sendEmail(any(), argThat(r -> r.getUserId().equals("VOL-3")));
    }

    @Test
    void neverThrows() {
        VolunteerEmailServiceImpl service = service(true, "noreply@example.org");
        when(contacts.findContactsByUserIds(ids)).thenThrow(new IllegalStateException("db down"));

        assertEquals(0, service.sendEmails("REQ-1", ids));
    }

    private static MatchedVolunteerRow row(String id, String email) {
        return new MatchedVolunteerRow() {
            public String getUserId() { return id; }
            public String getEmailAddress() { return email; }
            public String getPhoneNumber() { return null; }
        };
    }
}
