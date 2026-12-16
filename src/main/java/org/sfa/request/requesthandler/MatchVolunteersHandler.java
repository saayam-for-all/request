package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import org.sfa.request.config.SpringContext;
import org.sfa.request.dto.MatchVolunteersResultDTO;
import org.sfa.request.service.api.MatchingWorkflowService;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Step Function step: picks the matching route and finds the volunteers (issue #94).
 *
 * <pre>
 * input:  {"requestId": "REQ-..."}
 * output: {"route": "SELF_LEAD | CALAMITY | IN_PERSON | REMOTE", "requestId": "...",
 *          "requesterId": "...", "requestSubject": "...", "requestDescription": "...",
 *          "helpCategoryId": "...", "volunteers": [{"user_id": "SID-..."}]}
 * </pre>
 *
 * <p>SELF_LEAD always has an empty list, so the workflow must check {@code route} before
 * it checks whether any volunteers were found.
 *
 * <p>This is called by the Step Function, not by API Gateway, so it returns plain JSON
 * and lets exceptions through. The workflow's Retry and Catch rules depend on that.
 */
public class MatchVolunteersHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private final MatchingWorkflowService service;

    /** Used by AWS Lambda. */
    public MatchVolunteersHandler() {
        this(SpringContext.getContext().getBean(MatchingWorkflowService.class));
    }

    MatchVolunteersHandler(MatchingWorkflowService service) {
        this.service = service;
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> input, Context lambdaContext) {
        MatchVolunteersResultDTO result = service.matchVolunteers(StepInput.requestId(input));

        // Built as a Map because Lambda's own JSON conversion ignores @JsonProperty,
        // and the workflow reads "user_id".
        List<Map<String, String>> volunteers = result.volunteerIds().stream()
                .map(id -> Map.of("user_id", id))
                .toList();

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("route", result.route().name());
        output.put("requestId", result.requestId());
        output.put("requesterId", result.requesterId());
        output.put("requestSubject", result.requestSubject());
        output.put("requestDescription", result.requestDescription());
        output.put("helpCategoryId", result.helpCategoryId());
        output.put("volunteers", volunteers);
        return output;
    }
}
