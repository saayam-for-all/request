package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.WorkflowTaskToken;
import org.sfa.request.repository.WorkflowTaskTokenRepository;
import org.sfa.request.service.api.WorkflowCallbackService;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SubmitReassignmentDecisionServiceTest {

    private final WorkflowTaskTokenRepository workflowTaskTokenRepository = mock(WorkflowTaskTokenRepository.class);
    private final WorkflowCallbackService workflowCallbackService = mock(WorkflowCallbackService.class);
    private final SubmitReassignmentDecisionService service =
            new SubmitReassignmentDecisionService(workflowTaskTokenRepository, workflowCallbackService);

    @Test
    void resumesTheWorkflowWithTheAdminDecisionAndConsumesTheToken() {
        WorkflowTaskToken token = givenOpenToken();
        when(workflowCallbackService.sendSuccess(eq("token-1"), anyMap())).thenReturn(true);

        assertTrue(service.submit("REQ-1", "ADMIN-1", true));

        verify(workflowCallbackService).sendSuccess("token-1", Map.of("decision", Map.of("approved", true)));
        assertTrue(token.isConsumed());
        verify(workflowTaskTokenRepository).save(token);
    }

    @Test
    void resumesWithApprovedFalse() {
        givenOpenToken();
        when(workflowCallbackService.sendSuccess(eq("token-1"), anyMap())).thenReturn(true);

        assertFalse(service.submit("REQ-1", "ADMIN-1", false));

        verify(workflowCallbackService).sendSuccess("token-1", Map.of("decision", Map.of("approved", false)));
    }

    @Test
    void consumesTheTokenAndReportsConflictWhenTheWorkflowIsNoLongerWaiting() {
        WorkflowTaskToken token = givenOpenToken();
        when(workflowCallbackService.sendSuccess(eq("token-1"), anyMap())).thenReturn(false);

        assertThrows(ConflictException.class, () -> service.submit("REQ-1", "ADMIN-1", true));

        assertTrue(token.isConsumed());
        verify(workflowTaskTokenRepository).save(token);
    }

    @Test
    void throwsWhenNoOpenDecisionExists() {
        when(workflowTaskTokenRepository.findFirstByRequestIdAndPurposeAndConsumedFalseOrderByCreatedAtDesc(
                "REQ-1", WorkflowTaskTokenService.REASSIGNMENT_DECISION))
                .thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.submit("REQ-1", "ADMIN-1", true));
        verify(workflowCallbackService, never()).sendSuccess(any(), any());
    }

    private WorkflowTaskToken givenOpenToken() {
        WorkflowTaskToken token = new WorkflowTaskToken();
        token.setRequestId("REQ-1");
        token.setPurpose(WorkflowTaskTokenService.REASSIGNMENT_DECISION);
        token.setTaskToken("token-1");
        token.setConsumed(false);
        when(workflowTaskTokenRepository.findFirstByRequestIdAndPurposeAndConsumedFalseOrderByCreatedAtDesc(
                "REQ-1", WorkflowTaskTokenService.REASSIGNMENT_DECISION))
                .thenReturn(Optional.of(token));
        return token;
    }
}
