package org.sfa.request.service.api;

import org.sfa.request.dto.MatchVolunteersResultDTO;

/** The volunteer-matching steps that the Step Function runs (issue #94). */
public interface MatchingWorkflowService {

    /** Decides the route for a saved request and finds the volunteers to ask. Changes nothing. */
    MatchVolunteersResultDTO matchVolunteers(String requestId);

    /**
     * Records the creator as the LEAD volunteer of a self-led request. Safe to run
     * again for the same request, because the Step Function may retry it.
     *
     * @return the lead volunteer's user id
     */
    String assignSelfLead(String requestId);
}
