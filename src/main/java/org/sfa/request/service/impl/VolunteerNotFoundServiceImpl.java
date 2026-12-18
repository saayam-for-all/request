package org.sfa.request.service.impl;

import lombok.extern.slf4j.Slf4j;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.enums.NoMatchPolicy;
import org.sfa.request.model.enums.RequestStatusEnum;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.repository.RequestStatusRepository;
import org.sfa.request.service.api.NotificationLambdaService;
import org.sfa.request.service.api.VolunteerNotFoundService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Request #94, row 5: when matching ends with nobody, the request moves from
 * MATCHING_VOLUNTEER to VOLUNTEER_NOT_FOUND and the steward is alerted to review it
 * by hand.
 *
 * <p>Only a request still waiting for a volunteer moves: status MATCHING_VOLUNTEER
 * and no lead volunteer. The check and the update are one SQL statement, so a
 * volunteer's Accept arriving at the same moment cannot be overwritten.
 *
 * <p>Status ids come from {@link RequestStatusEnum}, which on this branch matches
 * the reported live database (MATCHING_VOLUNTEER = 1, VOLUNTEER_NOT_FOUND = 8).
 */
@Slf4j
@Service
public class VolunteerNotFoundServiceImpl implements VolunteerNotFoundService {

    private final RequestRepository requestRepository;
    private final RequestStatusRepository requestStatusRepository;
    private final NotificationLambdaService notificationLambdaService;
    private final NoMatchPolicy policy;

    public VolunteerNotFoundServiceImpl(
            RequestRepository requestRepository,
            RequestStatusRepository requestStatusRepository,
            NotificationLambdaService notificationLambdaService,
            @Value("${saayam.matching.no-match.policy:STEWARD_REVIEW}") NoMatchPolicy policy) {
        this.requestRepository = requestRepository;
        this.requestStatusRepository = requestStatusRepository;
        this.notificationLambdaService = notificationLambdaService;
        this.policy = policy;
    }

    @Override
    @Transactional
    public Outcome markNoMatch(String requestId) {
        Optional<Request> found = requestRepository.findById(requestId);
        if (found.isEmpty()) {
            log.warn("No-match reported for unknown request {}", requestId);
            return Outcome.REQUEST_NOT_FOUND;
        }
        Request request = found.get();

        if (!requestStatusRepository.existsById(RequestStatusEnum.VOLUNTEER_NOT_FOUND.getId())) {
            // Without the lookup row the UPDATE would write a null status and fail on the
            // foreign key. Keep the status; the workflow still alerts the steward.
            log.error("request_status has no row {} (VOLUNTEER_NOT_FOUND); request {} keeps its status",
                    RequestStatusEnum.VOLUNTEER_NOT_FOUND.getId(), requestId);
            return Outcome.STATUS_ROW_MISSING;
        }

        int updated = requestRepository.markVolunteerNotFoundIfUnassigned(
                requestId,
                RequestStatusEnum.MATCHING_VOLUNTEER.getId(),
                RequestStatusEnum.VOLUNTEER_NOT_FOUND.getId());
        if (updated == 0) {
            // The status read above can be older than the UPDATE's view, so a request that
            // another execution marked a moment ago may be reported as NOT_WAITING.
            // Both outcomes mean "do not alert again", so the difference is only in the log.
            if (request.getRequestStatus() != null && request.getRequestStatus().getRequestStatusId() != null
                    && request.getRequestStatus().getRequestStatusId() == RequestStatusEnum.VOLUNTEER_NOT_FOUND.getId()) {
                log.info("No-match reported again for request {}; already VOLUNTEER_NOT_FOUND", requestId);
                return Outcome.ALREADY_MARKED;
            }
            log.info("No-match reported for request {}, but it is no longer waiting for a volunteer; left as is",
                    requestId);
            return Outcome.NOT_WAITING;
        }

        log.info("Request {} set to VOLUNTEER_NOT_FOUND for steward review", requestId);
        return Outcome.MARKED;
    }

    @Override
    @Transactional(readOnly = true)
    public AlertResult alertSteward(String requestId) {
        Optional<Request> found = requestRepository.findById(requestId);
        if (found.isEmpty()) {
            log.warn("Steward alert asked for unknown request {}", requestId);
            return AlertResult.REQUEST_NOT_FOUND;
        }
        boolean sent = notificationLambdaService.notifyVolunteerNotFound(
                found.get(), policy == NoMatchPolicy.NOTIFY_REQUESTER);
        return sent ? AlertResult.SENT : AlertResult.NOT_CONFIGURED;
    }
}
