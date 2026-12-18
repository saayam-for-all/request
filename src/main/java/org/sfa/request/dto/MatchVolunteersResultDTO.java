package org.sfa.request.dto;

import org.sfa.request.model.enums.MatchingRoute;

import java.util.List;

/**
 * What the MatchVolunteers step found. Only what the workflow reads: Step Functions keeps every
 * step's output in its execution history, so request details stay out of it (BRD NFR-02).
 */
public record MatchVolunteersResultDTO(MatchingRoute route, String requestId, List<String> volunteerIds) {
}
