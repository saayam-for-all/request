package org.sfa.request.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import org.sfa.request.service.api.WorkStartedNotificationService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * Step S6 of Part 3 (OTP verification, issue #95).
 *
 * <p>Sends "Work Started" to the requester and the lead volunteer by SMS and email,
 * directly through SNS/SES like the OTP codes. In-app delivery is not included yet: it
 * needs a {@code WORK_STARTED} row in {@code notification_types}, and the shared in-app
 * message builder currently always writes "New help request ...".</p>
 *
 * <p>The notification is informational and must not hold up the workflow, so it is best
 * effort. It throws only when sends were attempted and every one failed, so Step
 * Functions can retry. A retry may send a party the message twice; that is acceptable
 * for a notification.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkStartedNotificationServiceImpl implements WorkStartedNotificationService {

    static final String SUBJECT = "Work on your Saayam request has started";

    private final UserContactRepository userContactRepository;
    private final SnsNotificationService snsNotificationService;
    private final EmailNotificationService emailNotificationService;

    @Override
    public WorkStartedNotificationResultDTO notifyWorkStarted(String requestId, String requesterId,
                                                              String leadVolunteerId) {
        requireText(requestId, "requestId");
        requireText(requesterId, "requesterId");
        requireText(leadVolunteerId, "leadVolunteerId");

        Delivery requester = deliver(OtpParty.REQUESTER, requesterId, requestId);
        Delivery volunteer = deliver(OtpParty.LEAD_VOLUNTEER, leadVolunteerId, requestId);

        boolean anyAttempted = requester.attempted > 0 || volunteer.attempted > 0;
        boolean anyDelivered = requester.delivered > 0 || volunteer.delivered > 0;
        if (anyAttempted && !anyDelivered) {
            Throwable cause = requester.lastFailure != null ? requester.lastFailure : volunteer.lastFailure;
            throw new WorkStartedNotificationFailedException(requestId, cause);
        }

        log.info("Work Started notification for request {}: requester notified={}, lead volunteer notified={}",
                requestId, requester.delivered > 0, volunteer.delivered > 0);
        return WorkStartedNotificationResultDTO.builder()
                .requestId(requestId)
                .requesterNotified(requester.delivered > 0)
                .leadVolunteerNotified(volunteer.delivered > 0)
                .build();
    }

    private Delivery deliver(OtpParty party, String userId, String requestId) {
        Delivery delivery = new Delivery();

        Optional<UserContactRow> found = userContactRepository.findContactByUserId(userId);
        if (found.isEmpty()) {
            log.warn("No contact details for {} {}; skipping Work Started notification for request {}",
                    party, userId, requestId);
            return delivery;
        }
        UserContactRow contact = found.get();

        NotificationEvent event = NotificationEvent.builder()
                .eventType(NotificationEventType.WORK_STARTED)
                .requestId(requestId)
                .subject(SUBJECT)
                .body(messageBody(party, requestId))
                .createdAt(ZonedDateTime.now())
                .build();

        if (StringUtils.hasText(contact.getPhoneNumber())) {
            delivery.attempted++;
            try {
                snsNotificationService.sendSms(event, new NotificationRecipient(
                        userId, NotificationChannel.SMS, contact.getPhoneNumber()));
                delivery.delivered++;
            } catch (RuntimeException e) {
                delivery.lastFailure = e;
                log.warn("Work Started SMS failed for {} {} on request {}", party, userId, requestId);
            }
        }

        if (StringUtils.hasText(contact.getEmailAddress())) {
            delivery.attempted++;
            try {
                emailNotificationService.sendEmail(event, new NotificationRecipient(
                        userId, NotificationChannel.EMAIL, contact.getEmailAddress()));
                delivery.delivered++;
            } catch (RuntimeException e) {
                delivery.lastFailure = e;
                log.warn("Work Started email failed for {} {} on request {}", party, userId, requestId);
            }
        }

        if (delivery.attempted == 0) {
            log.warn("{} {} has no phone number or email on file; skipping Work Started notification for request {}",
                    party, userId, requestId);
        }
        return delivery;
    }

    static String messageBody(OtpParty party, String requestId) {
        if (party == OtpParty.REQUESTER) {
            return "You and your volunteer have confirmed each other's codes. "
                    + "Work on your Saayam request " + requestId + " has started.";
        }
        return "You and the person you are helping have confirmed each other's codes. "
                + "You can now start work on Saayam request " + requestId + ".";
    }

    private static void requireText(String value, String field) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException(field + " is required");
        }
    }

    /** Per-party delivery counts. */
    private static final class Delivery {
        int attempted;
        int delivered;
        RuntimeException lastFailure;
    }
}
