package org.sfa.request.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.enums.MatchingRoute;
import org.sfa.request.repository.VolunteerMatchRepository;
import org.sfa.request.repository.projection.MatchedVolunteerRow;
import org.sfa.request.service.api.VolunteerMatchService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Finds the volunteers for each route, which {@link MatchingRouter} has already picked:
 *
 * <ul>
 *   <li><b>REMOTE</b>: location doesn't matter, so skills decide. Volunteers whose
 *       {@code user_skills} include the request's help category.</li>
 *   <li><b>IN_PERSON</b>: someone has to show up, so distance decides. Volunteers within a
 *       configurable radius of the help location, nearest first.</li>
 *   <li><b>CALAMITY</b> (issue #94): volunteers in a ring around the help location, skipping the
 *       inner zone where volunteers are probably affected too.</li>
 *   <li><b>SELF_LEAD</b> (issue #94): nobody. The workflow makes the creator the lead.</li>
 * </ul>
 *
 * <p>An empty list means nobody was found. This class doesn't change the request's status: what
 * happens next is request#88 row 5.
 */
@Slf4j
@Service
public class VolunteerMatchServiceImpl implements VolunteerMatchService {

    private final VolunteerMatchRepository volunteerMatchRepository;

    /** Outer radius for in-person proximity matching, in metres. */
    private final double inPersonRadiusMeters;

    /** Calamity requests: volunteers closer than this are skipped, in metres (default 2 mi). */
    private final double calamityExclusionRadiusMeters;

    /** Calamity requests: volunteers farther than this are skipped, in metres (default 5 mi). */
    private final double calamityOuterRadiusMeters;

    public VolunteerMatchServiceImpl(
            VolunteerMatchRepository volunteerMatchRepository,
            @Value("${saayam.matching.in-person.radius-meters:25000}") double inPersonRadiusMeters,
            @Value("${saayam.matching.calamity.exclusion-radius-meters:3218.69}") double calamityExclusionRadiusMeters,
            @Value("${saayam.matching.calamity.outer-radius-meters:8046.72}") double calamityOuterRadiusMeters) {
        if (calamityExclusionRadiusMeters < 0 || calamityOuterRadiusMeters <= calamityExclusionRadiusMeters) {
            // Fail at startup rather than silently matching nobody on every calamity.
            throw new IllegalArgumentException(
                    "saayam.matching.calamity radii must satisfy 0 <= exclusion-radius < outer-radius, got "
                            + calamityExclusionRadiusMeters + " and " + calamityOuterRadiusMeters);
        }
        this.volunteerMatchRepository = volunteerMatchRepository;
        this.inPersonRadiusMeters = inPersonRadiusMeters;
        this.calamityExclusionRadiusMeters = calamityExclusionRadiusMeters;
        this.calamityOuterRadiusMeters = calamityOuterRadiusMeters;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> findVolunteerIds(Request request, MatchingRoute route, int limit) {
        // The searches already leave out the creator. One extra row leaves room for the person being
        // helped, who is removed below, so a full search still gives `limit` volunteers.
        int fetch = limit + 1;
        List<MatchedVolunteerRow> rows = switch (route) {
            case SELF_LEAD -> List.of();
            case CALAMITY -> matchCalamityRing(request, fetch);
            case IN_PERSON -> matchByProximity(request, fetch);
            case REMOTE -> matchBySkill(request, fetch);
        };

        // Row 14: each volunteer once. Nobody is asked to help with their own request.
        List<String> ids = rows.stream()
                .map(MatchedVolunteerRow::getUserId)
                .distinct()
                .filter(id -> !id.equals(request.getCreatorId()) && !id.equals(request.getBeneficiaryId()))
                .limit(limit)
                .toList();

        if (ids.isEmpty() && route != MatchingRoute.SELF_LEAD) {
            log.info("No volunteers found for request {} on route {}", request.getRequestId(), route);
        }
        return ids;
    }

    /**
     * In-person calamity: volunteers in the ring between the exclusion and outer radii, centred on the
     * help location, or on the requester's saved location when the request has none. An empty ring
     * is not widened.
     *
     * <p><b>To be replaced:</b> swap this database search for Pradnya's AWS Location Service
     * search (request#88 row 9). Keep the same ring and nearest first.
     */
    private List<MatchedVolunteerRow> matchCalamityRing(Request request, int fetch) {
        return volunteerMatchRepository.findVolunteersInRingAroundRequest(
                request.getRequestId(), request.getCreatorId(),
                calamityExclusionRadiusMeters, calamityOuterRadiusMeters, fetch);
    }

    /**
     * In-person: volunteers near the help location, or near the requester's saved location when the
     * request has none (design decision, issue #94).
     *
     * <p><b>To be replaced:</b> swap this database search for Pradnya's AWS Location Service
     * search (request#88 row 9). Keep nearest first.
     */
    private List<MatchedVolunteerRow> matchByProximity(Request request, int fetch) {
        return volunteerMatchRepository.findVolunteersNearRequest(
                request.getRequestId(), request.getCreatorId(), inPersonRadiusMeters, fetch);
    }

    /** Remote: volunteers whose registered skills cover the request's help category. */
    private List<MatchedVolunteerRow> matchBySkill(Request request, int fetch) {
        String catId = request.getHelpCategory() != null ? request.getHelpCategory().getCatId() : null;
        if (!StringUtils.hasText(catId)) {
            log.warn("Request {} has no help category; no volunteers can be matched by skill",
                    request.getRequestId());
            return List.of();
        }
        return volunteerMatchRepository.findVolunteersByCategory(catId, request.getCreatorId(), fetch);
    }
}
