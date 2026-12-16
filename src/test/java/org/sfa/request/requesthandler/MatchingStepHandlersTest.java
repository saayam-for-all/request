package org.sfa.request.requesthandler;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.sfa.request.dto.MatchVolunteersResultDTO;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.enums.MatchingRoute;
import org.sfa.request.service.api.MatchingWorkflowService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The JSON contract between the Step Function and the two matching steps (issue #94). */
class MatchingStepHandlersTest {

    private final MatchingWorkflowService service = mock(MatchingWorkflowService.class);
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void matchVolunteersReturnsTheJsonTheWorkflowReads() throws Exception {
        when(service.matchVolunteers("REQ-1")).thenReturn(new MatchVolunteersResultDTO(
                MatchingRoute.REMOTE, "REQ-1", "SID-1", "Subject", "Description", "4.3.1", List.of("SID-2")));

        Map<String, Object> output =
                new MatchVolunteersHandler(service).handleRequest(Map.of("requestId", "REQ-1"), null);

        assertEquals(mapper.readTree("""
                {"route":"REMOTE","requestId":"REQ-1","requesterId":"SID-1","requestSubject":"Subject",
                 "requestDescription":"Description","helpCategoryId":"4.3.1","volunteers":[{"user_id":"SID-2"}]}
                """), mapper.readTree(mapper.writeValueAsString(output)));
    }

    @Test
    void assignSelfLeadReturnsTheLead() {
        when(service.assignSelfLead("REQ-1")).thenReturn("SID-1");

        assertEquals(Map.of("requestId", "REQ-1", "leadVolunteerId", "SID-1"),
                new AssignSelfLeadHandler(service).handleRequest(Map.of("requestId", "REQ-1"), null));
    }

    /** The workflow can only retry or catch an error that leaves the Lambda. */
    @Test
    void errorsReachTheWorkflow() {
        when(service.matchVolunteers("REQ-1")).thenThrow(new NotFoundException("missing"));

        assertThrows(NotFoundException.class,
                () -> new MatchVolunteersHandler(service).handleRequest(Map.of("requestId", "REQ-1"), null));
    }

    @Test
    void missingRequestIdIsRejected() {
        assertThrows(InvalidRequestException.class,
                () -> new MatchVolunteersHandler(service).handleRequest(Map.of(), null));
        assertThrows(InvalidRequestException.class,
                () -> new AssignSelfLeadHandler(service).handleRequest(null, null));
        verifyNoInteractions(service);
    }
}
