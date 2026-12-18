package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sfa.request.model.entity.WorkflowTaskToken;
import org.sfa.request.repository.WorkflowTaskTokenRepository;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkflowTaskTokenServiceTest {

    private static final String PURPOSE = WorkflowTaskTokenService.REASSIGNMENT_DECISION;

    private final WorkflowTaskTokenRepository workflowTaskTokenRepository = mock(WorkflowTaskTokenRepository.class);
    private final WorkflowTaskTokenService service = new WorkflowTaskTokenService(workflowTaskTokenRepository);

    @Test
    void storesANewOpenToken() {
        when(workflowTaskTokenRepository.findByRequestIdAndPurposeAndConsumedFalse("REQ-1", PURPOSE))
                .thenReturn(List.of());

        service.replaceOpenToken("REQ-1", PURPOSE, "token-1");

        ArgumentCaptor<WorkflowTaskToken> saved = ArgumentCaptor.forClass(WorkflowTaskToken.class);
        verify(workflowTaskTokenRepository).save(saved.capture());
        WorkflowTaskToken token = saved.getValue();
        assertEquals("REQ-1", token.getRequestId());
        assertEquals(PURPOSE, token.getPurpose());
        assertEquals("token-1", token.getTaskToken());
        assertFalse(token.isConsumed());
        assertNotNull(token.getCreatedAt());
    }

    @Test
    void retiresEarlierOpenTokensBeforeStoringTheNewOne() {
        WorkflowTaskToken earlier = new WorkflowTaskToken();
        earlier.setTaskToken("token-0");
        earlier.setConsumed(false);
        when(workflowTaskTokenRepository.findByRequestIdAndPurposeAndConsumedFalse("REQ-1", PURPOSE))
                .thenReturn(List.of(earlier));

        service.replaceOpenToken("REQ-1", PURPOSE, "token-1");

        assertTrue(earlier.isConsumed());
        ArgumentCaptor<WorkflowTaskToken> saved = ArgumentCaptor.forClass(WorkflowTaskToken.class);
        verify(workflowTaskTokenRepository, times(2)).save(saved.capture());
        assertSame(earlier, saved.getAllValues().get(0));
        assertEquals("token-1", saved.getAllValues().get(1).getTaskToken());
        assertFalse(saved.getAllValues().get(1).isConsumed());
    }
}
