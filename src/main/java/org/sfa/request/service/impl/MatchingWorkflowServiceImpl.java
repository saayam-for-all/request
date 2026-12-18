package org.sfa.request.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.sfa.request.dto.MatchVolunteersResultDTO;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.VolunteerAssigned;
import org.sfa.request.model.enums.MatchingRoute;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.repository.VolunteerAssignedRepository;
import org.sfa.request.service.api.MatchingWorkflowService;
import org.sfa.request.service.api.VolunteerMatchService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
public class MatchingWorkflowServiceImpl implements MatchingWorkflowService {

    private static final String LEAD = "LEAD";

    private final RequestRepository requestRepository;
    private final VolunteerAssignedRepository volunteerAssignedRepository;
    private final VolunteerMatchService volunteerMatchService;

    /** The most volunteers alerted for one request, on every route (ba#40 D6). */
    private final int maxVolunteers;

    public MatchingWorkflowServiceImpl(
            RequestRepository requestRepository,
            VolunteerAssignedRepository volunteerAssignedRepository,
            VolunteerMatchService volunteerMatchService,
            @Value("${saayam.matching.max-volunteers:25}") int maxVolunteers) {
        this.requestRepository = requestRepository;
        this.volunteerAssignedRepository = volunteerAssignedRepository;
        this.volunteerMatchService = volunteerMatchService;
        this.maxVolunteers = maxVolunteers;
    }

    @Override
    @Transactional(readOnly = true)
    public MatchVolunteersResultDTO matchVolunteers(String requestId) {
        Request request = findRequest(requestId);
        MatchingRules.requireWaitingForVolunteer(request);
        MatchingRoute route = MatchingRouter.route(request);

        List<String> volunteerIds = volunteerMatchService.findVolunteerIds(request, route, maxVolunteers);

        log.info("Request {} took route {} with {} volunteer(s)", requestId, route, volunteerIds.size());
        return new MatchVolunteersResultDTO(route, request.getRequestId(), volunteerIds);
    }

    /** Does not change the request's status: that is a separate part of issue #94. */
    @Override
    @Transactional
    public String assignSelfLead(String requestId) {
        Request request = findRequest(requestId);
        if (MatchingRouter.route(request) != MatchingRoute.SELF_LEAD) {
            throw new InvalidRequestException("Request " + requestId + " is not led by its creator");
        }

        String creatorId = request.getCreatorId();
        Optional<VolunteerAssigned> existingLead = volunteerAssignedRepository.findByRequestId(requestId).stream()
                .filter(assignment -> LEAD.equals(assignment.getVolunteerType()))
                .findFirst();

        if (existingLead.isPresent()) {
            if (!creatorId.equals(existingLead.get().getVolunteerId())) {
                throw new ConflictException("Request " + requestId + " already has another lead volunteer");
            }
            log.info("Creator is already the lead volunteer of request {}", requestId);
            return creatorId;
        }

        // Checked after the existing lead, so a retry still succeeds once the request is in progress.
        MatchingRules.requireWaitingForVolunteer(request);

        // createRequest has already set requests.lead_volunteer_id; this adds the matching row.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        volunteerAssignedRepository.save(VolunteerAssigned.builder()
                .requestId(requestId)
                .volunteerId(creatorId)
                .volunteerType(LEAD)
                .lastUpdateDate(now)
                .lastUpdatedAt(now)
                .build());
        log.info("Creator recorded as the lead volunteer of request {}", requestId);
        return creatorId;
    }

    private Request findRequest(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            throw new InvalidRequestException("requestId is required");
        }
        return requestRepository.findById(requestId)
                .orElseThrow(() -> new NotFoundException("Request " + requestId + " not found"));
    }
}
