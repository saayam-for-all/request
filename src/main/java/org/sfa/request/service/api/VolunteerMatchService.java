package org.sfa.request.service.api;

import org.sfa.request.model.entity.Request;
import org.sfa.request.model.enums.MatchingRoute;

import java.util.List;

public interface VolunteerMatchService {

    /**
     * The volunteers to alert for this route, best first: nearest for in-person and calamity, by
     * user ID for remote. Each volunteer appears once, never the creator or the person being helped,
     * and at most {@code limit} of them. SELF_LEAD always returns an empty list.
     */
    List<String> findVolunteerIds(Request request, MatchingRoute route, int limit);
}
