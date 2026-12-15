package org.sfa.request.service.impl;

import lombok.RequiredArgsConstructor;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.RequestStatus;
import org.sfa.request.model.enums.RequestStatusEnum;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.repository.RequestStatusRepository;
import org.sfa.request.service.api.StatusUpdateResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;

/**
 * System-scoped status writer for the Step Functions workflow (Part 3 steps
 * S7, S10 and S11). Statuses are resolved by the {@code req_status} name.
 * Numeric ids are not used, because the live {@code request_status} ids are
 * not confirmed against issue #88.
 */
@Service
@RequiredArgsConstructor
public class UpdateRequestStatusService {

    private final RequestRepository requestRepository;
    private final RequestStatusRepository requestStatusRepository;

    @Transactional
    public StatusUpdateResult update(String requestId, String targetStatus, String expectedCurrentStatus) {
        Request request = requestRepository.findById(requestId)
                .orElseThrow(() -> new NotFoundException("Request not found: " + requestId));

        RequestStatusEnum target = parse(targetStatus);
        RequestStatusEnum expected = parse(expectedCurrentStatus);
        String current = currentName(request);

        if (target.name().equals(current)) {
            return new StatusUpdateResult(true, current);
        }
        if (!expected.name().equals(current)) {
            return new StatusUpdateResult(false, current);
        }

        request.setRequestStatus(findStatusRow(target));
        request.setLastUpdatedAt(ZonedDateTime.now());
        requestRepository.save(request);
        return new StatusUpdateResult(true, target.name());
    }

    private RequestStatus findStatusRow(RequestStatusEnum target) {
        List<RequestStatus> matches = requestStatusRepository.findAll().stream()
                .filter(row -> target.name().equals(normalize(row.getStatus())))
                .toList();
        if (matches.isEmpty()) {
            throw new NotFoundException("Request status is not in the database: " + target.name());
        }
        if (matches.size() > 1) {
            throw new IllegalStateException("More than one request_status row is named " + target.name());
        }
        return matches.get(0);
    }

    private static String currentName(Request request) {
        RequestStatus status = request.getRequestStatus();
        if (status == null || status.getStatus() == null) {
            throw new IllegalStateException("Request " + request.getRequestId() + " has no status");
        }
        return normalize(status.getStatus());
    }

    /**
     * Same tolerance as {@code OtpContextServiceImpl}: the exact spelling in the live
     * {@code request_status} table is unconfirmed, so "In Progress" and "in-progress"
     * both match {@code IN_PROGRESS}.
     */
    private static String normalize(String statusName) {
        if (statusName == null) {
            return null;
        }
        return statusName.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
    }

    private static RequestStatusEnum parse(String statusName) {
        if (statusName == null || statusName.isBlank()) {
            throw new InvalidRequestException("Request status name is required");
        }
        try {
            return RequestStatusEnum.valueOf(statusName);
        } catch (IllegalArgumentException ex) {
            throw new InvalidRequestException("Unknown request status: " + statusName);
        }
    }
}
