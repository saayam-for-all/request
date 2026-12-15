package org.sfa.request.dto.notification;

public enum NotificationEventType {
    REQUEST_CREATED,
    REQUEST_UPDATED,
    REQUEST_CANCELLED,
    REQUEST_RESUMED,
    REQUEST_DELETED,
    VOLUNTEER_CHOSEN,
    /**
     * Verification failed or timed out and an admin must approve a new volunteer or
     * cancel the request (Part 3, step S8, issue #95).
     */
    REASSIGNMENT_REQUESTED
}
