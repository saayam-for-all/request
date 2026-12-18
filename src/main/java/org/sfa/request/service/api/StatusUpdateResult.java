package org.sfa.request.service.api;

/**
 * Result of a workflow status write. {@code updated} is false when the request
 * is no longer in the expected status, so a late Step Functions retry does not
 * overwrite a newer state. {@code currentStatus} is the name on the row after
 * the call.
 */
public record StatusUpdateResult(boolean updated, String currentStatus) {
}