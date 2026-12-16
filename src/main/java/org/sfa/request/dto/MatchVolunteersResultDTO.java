package org.sfa.request.dto;

import org.sfa.request.model.enums.MatchingRoute;

import java.util.List;

/** What the MatchVolunteers step found, plus the request details the later steps need. */
public record MatchVolunteersResultDTO(
        MatchingRoute route,
        String requestId,
        String requesterId,
        String requestSubject,
        String requestDescription,
        String helpCategoryId,
        List<String> volunteerIds) {
}
