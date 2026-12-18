package org.sfa.request.service.impl;

import lombok.RequiredArgsConstructor;
import org.sfa.request.model.entity.WorkflowTaskToken;
import org.sfa.request.repository.WorkflowTaskTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;

/**
 * Stores the task token for a wait state. A new token for the same request
 * and purpose retires any token that has not been used yet.
 */
@Service
@RequiredArgsConstructor
public class WorkflowTaskTokenService {

    static final String REASSIGNMENT_DECISION = "REASSIGNMENT_DECISION";

    private final WorkflowTaskTokenRepository workflowTaskTokenRepository;

    @Transactional
    public void replaceOpenToken(String requestId, String purpose, String taskToken) {
        workflowTaskTokenRepository.findByRequestIdAndPurposeAndConsumedFalse(requestId, purpose)
                .forEach(existing -> {
                    existing.setConsumed(true);
                    workflowTaskTokenRepository.save(existing);
                });

        WorkflowTaskToken token = new WorkflowTaskToken();
        token.setRequestId(requestId);
        token.setPurpose(purpose);
        token.setTaskToken(taskToken);
        token.setConsumed(false);
        token.setCreatedAt(ZonedDateTime.now());
        workflowTaskTokenRepository.save(token);
    }
}