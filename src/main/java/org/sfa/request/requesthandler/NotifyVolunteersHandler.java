package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import org.sfa.request.config.SpringContext;
import org.sfa.request.service.api.VolunteerAlertService;

import java.util.Map;

/**
 * Step Function step: saves in-app alerts for the volunteers that {@link MatchVolunteersHandler} found.
 *
 * <pre>
 * input:  {"requestId": "REQ-...", "volunteers": [{"user_id": "SID-..."}]}
 * output: {"requestId": "REQ-...", "alerted": 2}
 * </pre>
 */
public class NotifyVolunteersHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private final VolunteerAlertService service;

    /** Used by AWS Lambda. */
    public NotifyVolunteersHandler() {
        this(SpringContext.getContext().getBean(VolunteerAlertService.class));
    }

    NotifyVolunteersHandler(VolunteerAlertService service) {
        this.service = service;
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> input, Context lambdaContext) {
        String requestId = StepInput.requestId(input);
        int alerted = service.saveAlerts(requestId, StepInput.volunteerIds(input));
        return Map.of("requestId", requestId, "alerted", alerted);
    }
}
