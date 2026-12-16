package org.sfa.request.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.sfa.request.dto.notification.NotificationChannel;
import org.sfa.request.dto.notification.NotificationEvent;
import org.sfa.request.dto.notification.NotificationEventType;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.Request;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.service.api.InAppNotificationService;
import org.sfa.request.service.api.VolunteerAlertService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Sends the matched volunteers through the shared in-app notification code. All alerts of a
 * request are saved in one transaction, so a failure saves none of them.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VolunteerAlertServiceImpl implements VolunteerAlertService {

    private final RequestRepository requestRepository;
    private final InAppNotificationService inAppNotificationService;

    @Override
    @Transactional
    public int saveAlerts(String requestId, List<String> volunteerIds) {
        Request request = requestRepository.findById(requestId)
                .orElseThrow(() -> new NotFoundException("Request " + requestId + " not found"));
        if (!MatchingWorkflowServiceImpl.isMatchable(request)) {
            throw new ConflictException("Request " + requestId + " is not waiting for a volunteer");
        }

        NotificationEvent event = NotificationEvent.builder()
                .eventType(NotificationEventType.REQUEST_CREATED)
                .requestId(requestId)
                .requesterId(request.getCreatorId())
                .subject(request.getRequestSubject())
                .build();
        for (String volunteerId : volunteerIds) {
            inAppNotificationService.record(event,
                    new NotificationRecipient(volunteerId, NotificationChannel.IN_APP, null));
        }
        log.info("Saved {} volunteer alert(s) for request {}", volunteerIds.size(), requestId);
        return volunteerIds.size();
    }
}
