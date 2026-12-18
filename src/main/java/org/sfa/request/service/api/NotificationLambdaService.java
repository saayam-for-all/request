package org.sfa.request.service.api;

import org.sfa.request.dto.NearestVolunteerDto;
import org.sfa.request.dto.RequestDTO;
import org.sfa.request.model.entity.Request;

import java.util.List;

public interface NotificationLambdaService {
    void notifyNearbyVolunteers(Request savedRequest, RequestDTO requestDTO, List<NearestVolunteerDto> volunteers);

    /**
     * Request #94, row 5: alerts the stewards that a request matched no volunteer and,
     * when {@code notifyRequester} is true, tells the requester too.
     *
     * @return true if the alert was handed to the alert Lambda, false if the alert is not configured
     * @throws RuntimeException if the Lambda could not be invoked, so the workflow can retry
     */
    boolean notifyVolunteerNotFound(Request request, boolean notifyRequester);
}