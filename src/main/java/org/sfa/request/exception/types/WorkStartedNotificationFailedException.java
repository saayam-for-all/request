package org.sfa.request.exception.types;

/**
 * Every attempt to send the "Work Started" notification failed, for both parties
 * (Part 3, step S6, issue #95).
 *
 * <p><b>Retryable:</b> usually a transient SNS/SES failure. Thrown only when sends were
 * actually attempted and all of them errored; parties with no contact details on file
 * are skipped instead, because retrying cannot help them. In the state machine, match it
 * by its fully qualified class name
 * ({@code org.sfa.request.exception.types.WorkStartedNotificationFailedException}).</p>
 */
public class WorkStartedNotificationFailedException extends BaseException {

    public WorkStartedNotificationFailedException(String requestId, Throwable cause) {
        super("Could not send the Work Started notification for request " + requestId, cause);
    }
}
