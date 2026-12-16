package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import org.sfa.request.config.SpringContext;
import org.sfa.request.service.api.MatchingWorkflowService;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Step Function step: records the creator as the lead volunteer (issue #94). Runs only
 * when {@link MatchVolunteersHandler} returned the route SELF_LEAD.
 *
 * <pre>
 * input:  {"requestId": "REQ-..."}
 * output: {"requestId": "REQ-...", "leadVolunteerId": "SID-..."}
 * </pre>
 */
public class AssignSelfLeadHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private final MatchingWorkflowService service;

    /** Used by AWS Lambda. */
    public AssignSelfLeadHandler() {
        this(SpringContext.getContext().getBean(MatchingWorkflowService.class));
    }

    AssignSelfLeadHandler(MatchingWorkflowService service) {
        this.service = service;
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> input, Context lambdaContext) {
        String requestId = StepInput.requestId(input);
        String leadVolunteerId = service.assignSelfLead(requestId);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("requestId", requestId);
        output.put("leadVolunteerId", leadVolunteerId);
        return output;
    }
}
