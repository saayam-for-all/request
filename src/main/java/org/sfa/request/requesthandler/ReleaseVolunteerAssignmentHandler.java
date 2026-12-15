package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import org.sfa.request.config.SpringContext;
import org.sfa.request.service.impl.ReleaseVolunteerAssignmentService;

import java.util.Map;

/**
 * Step Functions task for Part 3 step S10. Removes one volunteer assignment
 * without a requester id. Status is changed by {@link UpdateRequestStatusHandler}.
 */
public class ReleaseVolunteerAssignmentHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private final ReleaseVolunteerAssignmentService releaseVolunteerAssignmentService;

    public ReleaseVolunteerAssignmentHandler() {
        this(SpringContext.getContext().getBean(ReleaseVolunteerAssignmentService.class));
    }

    ReleaseVolunteerAssignmentHandler(ReleaseVolunteerAssignmentService releaseVolunteerAssignmentService) {
        this.releaseVolunteerAssignmentService = releaseVolunteerAssignmentService;
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> input, Context context) {
        boolean released = releaseVolunteerAssignmentService.release(
                UpdateRequestStatusHandler.text(input, "requestId"),
                UpdateRequestStatusHandler.text(input, "volunteerId"));
        return Map.of("released", released);
    }
}