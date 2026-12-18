package org.sfa.request.service.impl;

import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.enums.RequestStatusEnum;

/**
 * The one status rule every matching step checks: in the request state diagram, matching only
 * runs while a request is Created or MatchingVolunteer.
 */
public final class MatchingRules {

    private MatchingRules() {
        // static helpers only
    }

    public static boolean isWaitingForVolunteer(Request request) {
        Integer statusId = request.getRequestStatus() != null
                ? request.getRequestStatus().getRequestStatusId() : null;
        return statusId != null && (statusId == RequestStatusEnum.CREATED.getId()
                || statusId == RequestStatusEnum.MATCHING_VOLUNTEER.getId());
    }

    /**
     * Fails instead of returning nothing, because "nobody found" could move a cancelled or deleted
     * request on to VOLUNTEER_NOT_FOUND. The workflow catches this and ends at RequestStopped.
     */
    public static void requireWaitingForVolunteer(Request request) {
        if (!isWaitingForVolunteer(request)) {
            throw new ConflictException("Request " + request.getRequestId() + " is not waiting for a volunteer");
        }
    }
}
