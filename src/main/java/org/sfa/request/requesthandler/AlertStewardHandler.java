package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import org.sfa.request.config.SpringContext;
import org.sfa.request.service.api.VolunteerNotFoundService;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Step Function step: request #94, row 5. Alerts the stewards that a request matched
 * nobody. Runs only after {@link MarkVolunteerNotFoundHandler} returned MARKED or
 * STATUS_ROW_MISSING.
 *
 * <pre>
 * input:  {"requestId": "REQ-..."}
 * output: {"requestId": "REQ-...", "alert": "SENT | NOT_CONFIGURED | REQUEST_NOT_FOUND"}
 * </pre>
 *
 * <p>A delivery failure is thrown, so the workflow's Retry rule sends the alert again
 * without repeating the status change.
 */
public class AlertStewardHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private final VolunteerNotFoundService service;

    /** Used by AWS Lambda. */
    public AlertStewardHandler() {
        this(SpringContext.getContext().getBean(VolunteerNotFoundService.class));
    }

    AlertStewardHandler(VolunteerNotFoundService service) {
        this.service = service;
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> input, Context lambdaContext) {
        String requestId = StepInput.requestId(input);
        VolunteerNotFoundService.AlertResult result = service.alertSteward(requestId);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("requestId", requestId);
        output.put("alert", result.name());
        return output;
    }
}
