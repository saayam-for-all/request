package org.sfa.request.requesthandler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import org.sfa.request.config.SpringContext;
import org.sfa.request.service.api.StatusUpdateResult;
import org.sfa.request.service.impl.UpdateRequestStatusService;

import java.util.Map;

/**
 * Step Functions task for Part 3 steps S7, S10 and S11.
 * Input: {@code requestId}, {@code targetStatus}, {@code expectedCurrentStatus}.
 */
public class UpdateRequestStatusHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    private final UpdateRequestStatusService updateRequestStatusService;

    public UpdateRequestStatusHandler() {
        this(SpringContext.getContext().getBean(UpdateRequestStatusService.class));
    }

    UpdateRequestStatusHandler(UpdateRequestStatusService updateRequestStatusService) {
        this.updateRequestStatusService = updateRequestStatusService;
    }

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> input, Context context) {
        StatusUpdateResult result = updateRequestStatusService.update(
                text(input, "requestId"),
                text(input, "targetStatus"),
                text(input, "expectedCurrentStatus"));
        return Map.of("updated", result.updated(), "currentStatus", result.currentStatus() == null ? "" : result.currentStatus());
    }

    static String text(Map<String, Object> input, String key) {
        Object value = input == null ? null : input.get(key);
        return value == null ? null : value.toString();
    }
}