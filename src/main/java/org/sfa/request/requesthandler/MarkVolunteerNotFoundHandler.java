package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import org.sfa.request.config.SpringContext;
import org.sfa.request.service.api.VolunteerNotFoundService;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Step Function step: request #94, row 5. Runs when the search found nobody, and moves a
 * request that is still waiting for a volunteer to VOLUNTEER_NOT_FOUND. Sends nothing:
 * the next step, {@link AlertStewardHandler}, alerts the steward, so the alert can be
 * retried on its own.
 *
 * <pre>
 * input:  {"requestId": "REQ-..."}
 * output: {"requestId": "REQ-...",
 *          "outcome": "MARKED | ALREADY_MARKED | NOT_WAITING | REQUEST_NOT_FOUND | STATUS_ROW_MISSING"}
 * </pre>
 *
 * <p>A missing requestId throws InvalidRequestException, which the workflow does not retry.
 */
public class MarkVolunteerNotFoundHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private final VolunteerNotFoundService service;

    /** Used by AWS Lambda. */
    public MarkVolunteerNotFoundHandler() {
        this(SpringContext.getContext().getBean(VolunteerNotFoundService.class));
    }

    MarkVolunteerNotFoundHandler(VolunteerNotFoundService service) {
        this.service = service;
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> input, Context lambdaContext) {
        String requestId = StepInput.requestId(input);
        VolunteerNotFoundService.Outcome outcome = service.markNoMatch(requestId);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("requestId", requestId);
        output.put("outcome", outcome.name());
        return output;
    }
}
