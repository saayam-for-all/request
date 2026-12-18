package org.sfa.request.exception.types;

/**
 * Saving a request's volunteer alerts failed and <b>nothing was saved</b>, because the alerts are saved
 * all or nothing. The matching workflow retries only this error, so a retry can never alert a volunteer
 * twice. Thrown by {@code NotifyVolunteersHandler}.
 */
public class AlertsNotSavedException extends BaseException {
    public AlertsNotSavedException(String message, Throwable cause) {
        super(message, cause);
    }
}
