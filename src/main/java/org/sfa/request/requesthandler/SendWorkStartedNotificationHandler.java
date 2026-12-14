package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import lombok.extern.slf4j.Slf4j;
import org.sfa.request.config.SpringContext;
import org.sfa.request.dto.WorkStartedNotificationResultDTO;
import org.sfa.request.service.api.WorkStartedNotificationService;

import java.util.Map;

/**
 * Lambda entry point for step S6 of Part 3 (OTP verification), issue #95.
 *
 * <p>Invoked by Step Functions after the verification resumes the workflow with
 * {@code VERIFIED}. Expected input (other fields are ignored):</p>
 *
 * <pre>{@code
 * {
 *   "requestId":       "...",   // from S0
 *   "requesterId":     "...",   // from S0
 *   "leadVolunteerId": "..."    // from S0
 * }
 * }</pre>
 *
 * <p>Errors, by fully qualified class name: {@code IllegalArgumentException} (bad input)
 * and {@code org.sfa.request.exception.types.WorkStartedNotificationFailedException}
 * (every send failed; retry, then continue to Part 4 even if it still fails).</p>
 */
@Slf4j
public class SendWorkStartedNotificationHandler
        implements RequestHandler<Map<String, Object>, WorkStartedNotificationResultDTO> {

    private WorkStartedNotificationService workStartedNotificationService;

    /** Used by the Lambda runtime; the Spring context is created on first invocation. */
    public SendWorkStartedNotificationHandler() {
    }

    /** Used by tests to supply the service directly. */
    SendWorkStartedNotificationHandler(WorkStartedNotificationService workStartedNotificationService) {
        this.workStartedNotificationService = workStartedNotificationService;
    }

    @Override
    public WorkStartedNotificationResultDTO handleRequest(Map<String, Object> input, Context lambdaContext) {
        if (input == null) {
            throw new IllegalArgumentException("Input is required");
        }
        return getService().notifyWorkStarted(
                text(input, "requestId"),
                text(input, "requesterId"),
                text(input, "leadVolunteerId"));
    }

    private static String text(Map<String, Object> input, String field) {
        Object value = input.get(field);
        return value == null ? null : value.toString();
    }

    private WorkStartedNotificationService getService() {
        if (workStartedNotificationService == null) {
            workStartedNotificationService =
                    SpringContext.getContext().getBean(WorkStartedNotificationService.class);
        }
        return workStartedNotificationService;
    }
}
