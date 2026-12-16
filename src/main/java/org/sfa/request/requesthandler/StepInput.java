package org.sfa.request.requesthandler;

import org.sfa.request.exception.types.InvalidRequestException;

import java.util.List;
import java.util.Map;

/** Reads the input that the Step Function passes to a step. */
final class StepInput {

    private StepInput() {
        // static helpers only
    }

    static String requestId(Map<String, Object> input) {
        if (input != null && input.get("requestId") instanceof String requestId && !requestId.isBlank()) {
            return requestId.trim();
        }
        throw new InvalidRequestException("requestId is required");
    }

    static List<String> volunteerIds(Map<String, Object> input) {
        if (input.get("volunteers") instanceof List<?> volunteers && !volunteers.isEmpty()) {
            return volunteers.stream().map(StepInput::volunteerId).toList();
        }
        throw new InvalidRequestException("volunteers is required");
    }

    private static String volunteerId(Object volunteer) {
        if (volunteer instanceof Map<?, ?> map && map.get("user_id") instanceof String id && !id.isBlank()) {
            return id;
        }
        throw new InvalidRequestException("each volunteer needs a user_id");
    }
}
