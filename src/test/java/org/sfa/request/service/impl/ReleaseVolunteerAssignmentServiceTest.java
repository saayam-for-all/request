package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.model.entity.VolunteerAssignment;
import org.sfa.request.repository.VolunteerAssignmentRepository;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReleaseVolunteerAssignmentServiceTest {

    private final VolunteerAssignmentRepository volunteerAssignmentRepository = mock(VolunteerAssignmentRepository.class);
    private final ReleaseVolunteerAssignmentService service =
            new ReleaseVolunteerAssignmentService(volunteerAssignmentRepository);

    @Test
    void deletesTheAssignment() {
        VolunteerAssignment assignment = new VolunteerAssignment();
        when(volunteerAssignmentRepository.findByRequestIdAndVolunteerId("REQ-1", "VOL-1"))
                .thenReturn(Optional.of(assignment));

        assertTrue(service.release("REQ-1", "VOL-1"));
        verify(volunteerAssignmentRepository).delete(assignment);
    }

    @Test
    void succeedsWhenTheAssignmentIsAlreadyGone() {
        when(volunteerAssignmentRepository.findByRequestIdAndVolunteerId("REQ-1", "VOL-1"))
                .thenReturn(Optional.empty());

        assertTrue(service.release("REQ-1", "VOL-1"));
        verify(volunteerAssignmentRepository, never()).delete(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsAMissingVolunteerId() {
        assertThrows(InvalidRequestException.class, () -> service.release("REQ-1", " "));
        verify(volunteerAssignmentRepository, never()).findByRequestIdAndVolunteerId(any(), any());
    }

    @Test
    void rejectsAMissingRequestId() {
        assertThrows(InvalidRequestException.class, () -> service.release(null, "VOL-1"));
        verify(volunteerAssignmentRepository, never()).findByRequestIdAndVolunteerId(any(), any());
    }
}