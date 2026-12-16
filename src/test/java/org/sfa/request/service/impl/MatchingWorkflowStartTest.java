package org.sfa.request.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.request.service.api.StepFunctionService;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** When Create Request starts the matching workflow. */
@ExtendWith(MockitoExtension.class)
class MatchingWorkflowStartTest {

    @Mock private StepFunctionService stepFunctionService;
    @InjectMocks private RequestServiceImpl requestService;

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clear();
    }

    @Test
    void startsOnlyAfterTheRequestIsCommitted() {
        TransactionSynchronizationManager.initSynchronization();
        start();
        verifyNoInteractions(stepFunctionService);

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(stepFunctionService).startExecution(argThat(input -> "REQ-1".equals(input.getRequestId())));
    }

    @Test
    void aFailedStartDoesNotFailTheRequest() {
        when(stepFunctionService.startExecution(any())).thenThrow(new IllegalStateException("AWS is down"));

        assertDoesNotThrow(this::start);
    }

    private void start() {
        ReflectionTestUtils.invokeMethod(requestService, "startMatchingAfterCommit", "REQ-1");
    }
}
