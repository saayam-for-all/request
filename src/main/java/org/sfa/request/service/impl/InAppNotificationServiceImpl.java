package org.sfa.request.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.sfa.request.dto.notification.NotificationEvent;
import org.sfa.request.dto.notification.NotificationEventType;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.model.entity.Notification;
import org.sfa.request.model.entity.NotificationChannelRef;
import org.sfa.request.model.entity.NotificationType;
import org.sfa.request.repository.NotificationChannelRepository;
import org.sfa.request.repository.NotificationRepository;
import org.sfa.request.repository.NotificationTypeRepository;
import org.sfa.request.service.api.InAppNotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.ZonedDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Writes in-app notifications into the shared {@code notifications} table.
 *
 * <p>{@code type_id} and {@code channel_id} are NOT NULL foreign keys, so the
 * {@code notification_types} and {@code notification_channels} lookup tables must be
 * seeded before this can run.
 *
 * <p>Changed from {@code dev}: the two lookup IDs are remembered after the first time, instead of
 * being read again for every volunteer (25 volunteers used to mean 50 identical lookups). They
 * are fixed reference data. A missing row is not remembered, so it is found once the DB team adds it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InAppNotificationServiceImpl implements InAppNotificationService {

    /** Channel name expected in the {@code notification_channels} lookup table. */
    static final String IN_APP_CHANNEL_NAME = "IN_APP";

    /** Status value from the PostgreSQL {@code status_type} enum. */
    private static final String STATUS_UNREAD = "unread";

    /** Waiting for Accept or Deny. The volunteer service changes it when the volunteer answers. */
    private static final String ACTION_PENDING = "PENDING";

    private final NotificationRepository notificationRepository;
    private final NotificationTypeRepository notificationTypeRepository;
    private final NotificationChannelRepository notificationChannelRepository;

    /** Type name to {@code notification_types.type_id}, filled on first use. */
    private final Map<String, Integer> typeIds = new ConcurrentHashMap<>();

    /** Channel name to {@code notification_channels.channel_id}, filled on first use. */
    private final Map<String, Integer> channelIds = new ConcurrentHashMap<>();

    @Override
    @Transactional
    public void record(NotificationEvent event, NotificationRecipient recipient) {
        Integer typeId = typeIds.computeIfAbsent(event.getEventType().name(), name -> notificationTypeRepository
                .findByTypeName(name)
                .map(NotificationType::getTypeId)
                .orElseThrow(() -> new IllegalStateException(
                        "notification_types is missing row '" + name + "'. Seed the notification lookup tables.")));

        Integer channelId = channelIds.computeIfAbsent(IN_APP_CHANNEL_NAME, name -> notificationChannelRepository
                .findByChannelName(name)
                .map(NotificationChannelRef::getChannelId)
                .orElseThrow(() -> new IllegalStateException(
                        "notification_channels is missing row '" + name + "'. Seed the notification lookup tables.")));

        ZonedDateTime now = ZonedDateTime.now();

        Notification notification = Notification.builder()
                .userId(recipient.getUserId())
                .typeId(typeId)
                .channelId(channelId)
                .message(buildMessage(event))
                .status(STATUS_UNREAD)
                .createdAt(now)
                .lastUpdateDate(now)
                .requestId(event.getRequestId())
                // Only a new request asks the volunteer for an answer.
                .actionStatus(event.getEventType() == NotificationEventType.REQUEST_CREATED ? ACTION_PENDING : null)
                .build();

        notificationRepository.save(notification);

        log.info("Recorded in-app {} notification for request {} to user {}",
                event.getEventType(), event.getRequestId(), recipient.getUserId());
    }

    private String buildMessage(NotificationEvent event) {
        String subject = StringUtils.hasText(event.getSubject())
                ? event.getSubject()
                : "New help request";

        String category = event.getAttributes() != null
                ? event.getAttributes().get("helpCategory")
                : null;

        StringBuilder message = new StringBuilder("New help request");
        if (StringUtils.hasText(category)) {
            message.append(" in ").append(category);
        }
        message.append(": ").append(subject);
        if (StringUtils.hasText(event.getRequestId())) {
            message.append(" (").append(event.getRequestId()).append(')');
        }
        return message.toString();
    }
}
