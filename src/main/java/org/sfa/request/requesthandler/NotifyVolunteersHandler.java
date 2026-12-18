package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import org.sfa.request.config.SpringContext;
import org.sfa.request.exception.types.AlertsNotSavedException;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.service.api.VolunteerAlertService;
import org.sfa.request.service.api.VolunteerEmailService;

import java.util.List;
import java.util.Map;

/**
 * Step Function step: saves website alerts for the volunteers that {@link MatchVolunteersHandler} found,
 * then emails them. Emails are switched off by default (see {@code org.sfa.request.service.email}).
 *
 * <pre>
 * input:  {"requestId": "REQ-...", "volunteers": [{"user_id": "SID-..."}]}
 * output: {"requestId": "REQ-...", "alerted": 2, "emailed": 0}
 * </pre>
 */
public class NotifyVolunteersHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private final VolunteerAlertService alerts;
    private final VolunteerEmailService emails;

    /** Used by AWS Lambda. */
    public NotifyVolunteersHandler() {
        this(SpringContext.getContext().getBean(VolunteerAlertService.class),
                SpringContext.getContext().getBean(VolunteerEmailService.class));
    }

    NotifyVolunteersHandler(VolunteerAlertService alerts, VolunteerEmailService emails) {
        this.alerts = alerts;
        this.emails = emails;
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> input, Context lambdaContext) {
        String requestId = StepInput.requestId(input);
        List<String> volunteerIds = StepInput.volunteerIds(input);
        // 1. Website alerts, all or nothing. Saved for good once this returns.
        int alerted;
        try {
            alerted = alerts.saveAlerts(requestId, volunteerIds);
        } catch (ConflictException e) {
            throw e;  // the request stopped waiting: the workflow ends at RequestStopped
        } catch (RuntimeException e) {
            // Nothing was saved, so the workflow may safely retry (see the ASL file).
            throw new AlertsNotSavedException("No alerts were saved for request " + requestId, e);
        }
        // 2. Emails, only after that, because an email cannot be taken back. Never throws.
        int emailed = emails.sendEmails(requestId, volunteerIds);
        return Map.of("requestId", requestId, "alerted", alerted, "emailed", emailed);
    }
}
