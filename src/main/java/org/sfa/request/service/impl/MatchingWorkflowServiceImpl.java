package org.sfa.request.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.sfa.request.dto.MatchVolunteersResultDTO;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.VolunteerAssigned;
import org.sfa.request.model.enums.MatchingRoute;
import org.sfa.request.model.enums.RequestStatusEnum;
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

    /** Cap on volunteers handed to the workflow. The skill search has no limit of its own. */
    private final int maxVolunteers;

    public MatchingWorkflowServiceImpl(
            RequestRepository requestRepository,
            VolunteerAssignedRepository volunteerAssignedRepository,
            VolunteerMatchService volunteerMatchService,
            @Value("${saayam.matching.workflow.max-volunteers:25}") int maxVolunteers) {
        this.requestRepository = requestRepository;
        this.volunteerAssignedRepository = volunteerAssignedRepository;
        this.volunteerMatchService = volunteerMatchService;
        this.maxVolunteers = maxVolunteers;
    }

    @Override
    @Transactional(readOnly = true)
    public MatchVolunteersResultDTO matchVolunteers(String requestId) {
        Request request = findRequest(requestId);
        requireMatchable(request);
        MatchingRoute route = MatchingRouter.route(request);

        // One volunteer can have several recipients (in-app and email), so keep each id once.
        // The person being helped is never asked to volunteer for their own request.
        List<String> volunteerIds = volunteerMatchService.resolveMatchedVolunteerRecipients(request).stream()
                .map(NotificationRecipient::getUserId)
                .distinct()
                .filter(id -> !id.equals(request.getCreatorId()) && !id.equals(request.getBeneficiaryId()))
                .limit(maxVolunteers)
                .toList();

        log.info("Request {} took route {} with {} volunteer(s)", requestId, route, volunteerIds.size());

        return new MatchVolunteersResultDTO(
                route,
                request.getRequestId(),
                request.getCreatorId(),
                request.getRequestSubject(),
                request.getRequestDescription(),
                request.getHelpCategory() != null ? request.getHelpCategory().getCatId() : null,
                volunteerIds);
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
        requireMatchable(request);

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

    /**
     * In the request state diagram, matching only starts from Created or MatchingVolunteer.
     * This fails instead of returning an empty list, because an empty list means "nobody
     * found" and could move a deleted or cancelled request to VOLUNTEER_NOT_FOUND.
     */
    private static void requireMatchable(Request request) {
        if (!isMatchable(request)) {
            throw new ConflictException("Request " + request.getRequestId() + " is not waiting for a volunteer");
        }
    }

    static boolean isMatchable(Request request) {
        Integer statusId = request.getRequestStatus() != null
                ? request.getRequestStatus().getRequestStatusId() : null;
        return statusId != null && (statusId == RequestStatusEnum.CREATED.getId()
                || statusId == RequestStatusEnum.MATCHING_VOLUNTEER.getId());
    }

    private Request findRequest(String requestId) {
        if (requestId == null || requestId.isBlank()) {
            throw new InvalidRequestException("requestId is required");
        }
        return requestRepository.findById(requestId)
                .orElseThrow(() -> new NotFoundException("Request " + requestId + " not found"));
    }
}
