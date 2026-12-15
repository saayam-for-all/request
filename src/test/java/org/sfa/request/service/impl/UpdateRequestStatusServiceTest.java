package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.RequestStatus;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.repository.RequestStatusRepository;
import org.sfa.request.service.api.StatusUpdateResult;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UpdateRequestStatusServiceTest {

    private final RequestRepository requestRepository = mock(RequestRepository.class);
    private final RequestStatusRepository requestStatusRepository = mock(RequestStatusRepository.class);
    private final UpdateRequestStatusService service =
            new UpdateRequestStatusService(requestRepository, requestStatusRepository);

    @Test
    void movesInProgressRequestToVolunteerReassignmentByStatusName() {
        Request request = requestWith("IN_PROGRESS");
        RequestStatus target = status("VOLUNTEER_REASSIGNMENT");
        when(requestRepository.findById("REQ-1")).thenReturn(Optional.of(request));
        when(requestStatusRepository.findAll()).thenReturn(List.of(status("IN_PROGRESS"), target));

        StatusUpdateResult result = service.update("REQ-1", "VOLUNTEER_REASSIGNMENT", "IN_PROGRESS");

        assertTrue(result.updated());
        assertEquals("VOLUNTEER_REASSIGNMENT", result.currentStatus());
        assertSame(target, request.getRequestStatus());
        verify(requestRepository).save(request);
        verify(requestStatusRepository, never()).findById(any());
    }

    @Test
    void matchesStatusNamesRegardlessOfCaseSpacesAndHyphens() {
        Request request = requestWith("In Progress");
        RequestStatus target = status("volunteer-reassignment");
        when(requestRepository.findById("REQ-1")).thenReturn(Optional.of(request));
        when(requestStatusRepository.findAll()).thenReturn(List.of(target));

        StatusUpdateResult result = service.update("REQ-1", "VOLUNTEER_REASSIGNMENT", "IN_PROGRESS");

        assertTrue(result.updated());
        assertSame(target, request.getRequestStatus());
    }

    @Test
    void refusesWhenCurrentStatusIsNotTheExpectedOne() {
        Request request = requestWith("CANCELLED");
        when(requestRepository.findById("REQ-1")).thenReturn(Optional.of(request));

        StatusUpdateResult result = service.update("REQ-1", "VOLUNTEER_REASSIGNMENT", "IN_PROGRESS");

        assertFalse(result.updated());
        assertEquals("CANCELLED", result.currentStatus());
        verify(requestRepository, never()).save(request);
        verify(requestStatusRepository, never()).findAll();
    }

    @Test
    void treatsAnExistingTargetStatusAsSuccessWithoutWriting() {
        Request request = requestWith("VOLUNTEER_REASSIGNMENT");
        when(requestRepository.findById("REQ-1")).thenReturn(Optional.of(request));

        StatusUpdateResult result = service.update("REQ-1", "VOLUNTEER_REASSIGNMENT", "IN_PROGRESS");

        assertTrue(result.updated());
        assertEquals("VOLUNTEER_REASSIGNMENT", result.currentStatus());
        verify(requestRepository, never()).save(request);
    }

    @Test
    void throwsWhenTheTargetStatusRowIsMissing() {
        Request request = requestWith("IN_PROGRESS");
        when(requestRepository.findById("REQ-1")).thenReturn(Optional.of(request));
        when(requestStatusRepository.findAll()).thenReturn(List.of(status("IN_PROGRESS")));

        assertThrows(NotFoundException.class,
                () -> service.update("REQ-1", "VOLUNTEER_REASSIGNMENT", "IN_PROGRESS"));
        verify(requestRepository, never()).save(request);
    }

    @Test
    void throwsWhenTwoStatusRowsShareTheTargetName() {
        Request request = requestWith("IN_PROGRESS");
        when(requestRepository.findById("REQ-1")).thenReturn(Optional.of(request));
        when(requestStatusRepository.findAll())
                .thenReturn(List.of(status("VOLUNTEER_REASSIGNMENT"), status("Volunteer Reassignment")));

        assertThrows(IllegalStateException.class,
                () -> service.update("REQ-1", "VOLUNTEER_REASSIGNMENT", "IN_PROGRESS"));
        verify(requestRepository, never()).save(request);
    }

    @Test
    void throwsWhenTheRequestHasNoStatus() {
        Request request = new Request();
        request.setRequestId("REQ-1");
        when(requestRepository.findById("REQ-1")).thenReturn(Optional.of(request));

        assertThrows(IllegalStateException.class,
                () -> service.update("REQ-1", "VOLUNTEER_REASSIGNMENT", "IN_PROGRESS"));
        verify(requestRepository, never()).save(request);
    }

    @Test
    void throwsWhenTheStatusNameIsUnknown() {
        when(requestRepository.findById("REQ-1")).thenReturn(Optional.of(requestWith("IN_PROGRESS")));

        assertThrows(InvalidRequestException.class,
                () -> service.update("REQ-1", "NOT_A_STATUS", "IN_PROGRESS"));
    }

    @Test
    void throwsWhenTheRequestDoesNotExist() {
        when(requestRepository.findById("REQ-1")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class,
                () -> service.update("REQ-1", "VOLUNTEER_REASSIGNMENT", "IN_PROGRESS"));
    }

    private static Request requestWith(String statusName) {
        Request request = new Request();
        request.setRequestId("REQ-1");
        request.setRequestStatus(status(statusName));
        return request;
    }

    private static RequestStatus status(String statusName) {
        RequestStatus status = new RequestStatus();
        status.setStatus(statusName);
        return status;
    }
}
