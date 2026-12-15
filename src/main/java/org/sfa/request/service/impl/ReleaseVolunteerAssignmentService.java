package org.sfa.request.service.impl;

import lombok.RequiredArgsConstructor;
import org.sfa.request.model.entity.VolunteerAssignment;
import org.sfa.request.repository.VolunteerAssignmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * System-scoped removal of one volunteer assignment (Part 3 step S10).
 * The requester-scoped delete endpoint cannot be called by the workflow.
 * A missing row is success, so a Step Functions retry after a completed
 * release does not fail.
 */
@Service
@RequiredArgsConstructor
public class ReleaseVolunteerAssignmentService {

    private final VolunteerAssignmentRepository volunteerAssignmentRepository;

    @Transactional
    public boolean release(String requestId, String volunteerId) {
        Optional<VolunteerAssignment> assignment =
                volunteerAssignmentRepository.findByRequestIdAndVolunteerId(requestId, volunteerId);
        assignment.ifPresent(volunteerAssignmentRepository::delete);
        return true;
    }
}