package org.sfa.request.service.email;

import lombok.extern.slf4j.Slf4j;
import org.sfa.request.dto.notification.NotificationChannel;
import org.sfa.request.dto.notification.NotificationEvent;
import org.sfa.request.dto.notification.NotificationEventType;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.model.entity.Request;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.repository.VolunteerMatchRepository;
import org.sfa.request.repository.projection.MatchedVolunteerRow;
import org.sfa.request.service.api.EmailNotificationService;
import org.sfa.request.service.api.VolunteerEmailService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Sends one email to each matched volunteer who should get one. Called by NotifyVolunteers <b>after</b> the
 * website alerts are saved, because a sent email cannot be taken back if saving fails.
 *
 * <p><b>Switched off by default</b> ({@code VOLUNTEER_EMAILS_ENABLED=false}). Why, what it waits for and
 * where each row plugs in: see {@code package-info.java} in this package. Do not edit this class for
 * rows 17, 21 or 22: replace the matching plug-in instead.
 *
 * <p>An email problem never fails the workflow step. A failed step could run again and alert people
 * twice, and the website alerts are already saved.
 */
@Slf4j
@Service
public class VolunteerEmailServiceImpl implements VolunteerEmailService {

    private final RequestRepository requestRepository;
    private final VolunteerMatchRepository volunteerMatchRepository;
    private final EmailNotificationService emailNotificationService;
    private final VolunteerEmailPolicy policy;
    private final VolunteerEmailContent content;
    private final VolunteerEmailFailureHandler failureHandler;
    private final boolean enabled;
    private final String sender;

    public VolunteerEmailServiceImpl(RequestRepository requestRepository,
                                     VolunteerMatchRepository volunteerMatchRepository,
                                     EmailNotificationService emailNotificationService,
                                     VolunteerEmailPolicy policy,
                                     VolunteerEmailContent content,
                                     VolunteerEmailFailureHandler failureHandler,
                                     @Value("${saayam.alerts.email.enabled:false}") boolean enabled,
                                     @Value("${ses.sender.email:}") String sender) {
        this.requestRepository = requestRepository;
        this.volunteerMatchRepository = volunteerMatchRepository;
        this.emailNotificationService = emailNotificationService;
        this.policy = policy;
        this.content = content;
        this.failureHandler = failureHandler;
        this.enabled = enabled;
        this.sender = sender;
    }

    @Override
    @Transactional(readOnly = true)
    public int sendEmails(String requestId, List<String> volunteerIds) {
        if (!enabled) {
            log.info("Volunteer emails are switched off; request {} gets website alerts only", requestId);
            return 0;
        }
        if (!StringUtils.hasText(sender)) {
            log.error("VOLUNTEER_EMAILS_ENABLED is true but AWS_SES_SENDER_EMAIL is empty; "
                    + "no emails sent for request {}", requestId);
            return 0;
        }
        try {
            Request request = requestRepository.findById(requestId).orElse(null);
            if (request == null) {
                log.warn("Request {} not found; no emails sent", requestId);
                return 0;
            }
            int sent = 0;
            // Looked up here, not passed through the workflow, so the newest address is used.
            for (MatchedVolunteerRow volunteer : volunteerMatchRepository.findContactsByUserIds(volunteerIds)) {
                if (sendOne(request, volunteer)) {
                    sent++;
                }
            }
            log.info("Sent {} volunteer email(s) for request {}", sent, requestId);
            return sent;
        } catch (RuntimeException e) {
            log.error("Volunteer emails for request {} stopped early", requestId, e);
            return 0;
        }
    }

    private boolean sendOne(Request request, MatchedVolunteerRow volunteer) {
        try {
            if (!policy.shouldEmail(volunteer, request)) {
                return false;
            }
            VolunteerEmailContent.Email email = content.build(request, volunteer);
            NotificationEvent event = NotificationEvent.builder()
                    .eventType(NotificationEventType.REQUEST_CREATED)
                    .requestId(request.getRequestId())
                    .requesterId(request.getCreatorId())
                    .subject(email.subject())
                    .body(email.body())
                    .build();
            emailNotificationService.sendEmail(event, new NotificationRecipient(
                    volunteer.getUserId(), NotificationChannel.EMAIL, volunteer.getEmailAddress()));
            return true;
        } catch (RuntimeException e) {
            try {
                failureHandler.onFailure(request.getRequestId(), volunteer, e);
            } catch (RuntimeException ignored) {
                log.error("Email failure handler failed for volunteer {}", volunteer.getUserId(), ignored);
            }
            return false;
        }
    }
}
