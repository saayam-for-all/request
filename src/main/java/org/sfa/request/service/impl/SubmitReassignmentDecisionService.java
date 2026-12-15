package org.sfa.request.service.impl;

import lombok.RequiredArgsConstructor;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.WorkflowTaskToken;
import org.sfa.request.repository.WorkflowTaskTokenRepository;
import org.sfa.request.service.api.WorkflowCallbackService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 * Admin decision for Part 3 step S9. Resumes the waiting state with
 * {@code {decision: {approved: true/false}}}. The workflow, not this service, then
 * releases the volunteer or cancels the request.
 */
@Service
@RequiredArgsConstructor
public class SubmitReassignmentDecisionService {

    private final WorkflowTaskTokenRepository workflowTaskTokenRepository;
    private final WorkflowCallbackService workflowCallbackService;

    /**
     * The token is marked consumed even when the workflow can no longer be resumed,
     * so a dead token is never offered to the admin again.
     */
    @Transactional(noRollbackFor = ConflictException.class)
    public boolean submit(String requestId, String adminId, boolean approved) {
        if (!StringUtils.hasText(requestId) || !StringUtils.hasText(adminId)) {
            throw new InvalidRequestException("requestId and adminId are required");
        }
        WorkflowTaskToken token = workflowTaskTokenRepository
                .findFirstByRequestIdAndPurposeAndConsumedFalseOrderByCreatedAtDesc(
                        requestId, WorkflowTaskTokenService.REASSIGNMENT_DECISION)
                .orElseThrow(() -> new NotFoundException(
                        "No open reassignment decision for request " + requestId));

        boolean resumed = workflowCallbackService.sendSuccess(
                token.getTaskToken(), Map.of("decision", Map.of("approved", approved)));
        token.setConsumed(true);
        workflowTaskTokenRepository.save(token);

        if (!resumed) {
            throw new ConflictException(
                    "The reassignment decision for request " + requestId + " is no longer pending");
        }
        return approved;
    }
}
