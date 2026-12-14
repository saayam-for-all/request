package org.sfa.request.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Result of the "Work Started" notification (Part 3, step S6, issue #95).
 * A party counts as notified if at least one channel (SMS or email) delivered.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkStartedNotificationResultDTO {

    private String requestId;

    private boolean requesterNotified;

    private boolean leadVolunteerNotified;
}
