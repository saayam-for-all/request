package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.request.dto.EnumsResponse;
import org.sfa.request.model.entity.RequestFor;
import org.sfa.request.model.entity.RequestIsLeadVolunteer;
import org.sfa.request.model.entity.RequestPriority;
import org.sfa.request.model.entity.RequestStatus;
import org.sfa.request.model.entity.RequestType;
import org.sfa.request.repository.RequestForRepository;
import org.sfa.request.repository.RequestIsLeadVolunteerRepository;
import org.sfa.request.repository.RequestPriorityRepository;
import org.sfa.request.repository.RequestStatusRepository;
import org.sfa.request.repository.RequestTypeRepository;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.when;

/**
 * Service-layer tests for getAllEnums: all five lookup tables are returned, read
 * from the database, keyed by id and ordered by id.
 */
@ExtendWith(MockitoExtension.class)
class EnumServiceImplTest {

    @Mock private RequestForRepository requestForRepository;
    @Mock private RequestPriorityRepository requestPriorityRepository;
    @Mock private RequestStatusRepository requestStatusRepository;
    @Mock private RequestTypeRepository requestTypeRepository;
    @Mock private RequestIsLeadVolunteerRepository requestIsLeadVolunteerRepository;

    @InjectMocks
    private EnumServiceImpl enumService;

    private RequestStatus status(int id, String name) {
        RequestStatus s = new RequestStatus();
        s.setRequestStatusId(id);
        s.setStatus(name);
        return s;
    }

    private RequestPriority priority(int id, String name) {
        RequestPriority p = new RequestPriority();
        p.setPriorityId(id);
        p.setPriority(name);
        return p;
    }

    private RequestType type(int id, String name) {
        RequestType t = new RequestType();
        t.setRequestTypeId(id);
        t.setType(name);
        return t;
    }

    private RequestFor requestFor(int id, String name) {
        RequestFor f = new RequestFor();
        f.setRequestForId(id);
        f.setRequestFor(name);
        return f;
    }

    private RequestIsLeadVolunteer isLead(int id, String name) {
        RequestIsLeadVolunteer l = new RequestIsLeadVolunteer();
        l.setReqIsleadId(id);
        l.setReqIslead(name);
        return l;
    }

    /** Seeds every repository with the values the deployed database holds. */
    private void stubAllTables() {
        when(requestStatusRepository.findAll()).thenReturn(List.of(
                status(0, "CREATED"), status(1, "MATCHING_VOLUNTEER"), status(2, "IN_PROGRESS"),
                status(3, "RESOLVED"), status(4, "CANCELLED"), status(5, "DELETED"),
                status(6, "RATED_BY_REQUESTER"), status(7, "RATED_BY_VOLUNTEER"),
                status(8, "VOLUNTEER_NOT_FOUND"), status(9, "VOLUNTEER_REASSIGNMENT")));
        when(requestPriorityRepository.findAll()).thenReturn(List.of(
                priority(0, "LOW"), priority(1, "MEDIUM"), priority(2, "HIGH"), priority(3, "CRITICAL")));
        when(requestTypeRepository.findAll()).thenReturn(List.of(
                type(0, "IN_PERSON"), type(1, "REMOTE")));
        when(requestForRepository.findAll()).thenReturn(List.of(
                requestFor(0, "SELF"), requestFor(1, "OTHER")));
        when(requestIsLeadVolunteerRepository.findAll()).thenReturn(List.of(
                isLead(0, "NO"), isLead(1, "YES")));
    }

    @Test
    void returnsAllFiveEnumTables() {
        stubAllTables();

        EnumsResponse response = enumService.getAllEnums();

        assertNotNull(response.getRequestStatus(), "requestStatus missing");
        assertNotNull(response.getRequestPriority(), "requestPriority missing");
        assertNotNull(response.getRequestType(), "requestType missing");
        assertNotNull(response.getRequestFor(), "requestFor missing");
        assertNotNull(response.getRequestIsLeadVolunteer(), "requestIsLeadVolunteer missing");
    }

    @Test
    void returnsTheValuesHeldInTheDatabase() {
        stubAllTables();

        EnumsResponse response = enumService.getAllEnums();

        assertEquals(10, response.getRequestStatus().size());
        assertEquals("CREATED", response.getRequestStatus().get(0));
        assertEquals("MATCHING_VOLUNTEER", response.getRequestStatus().get(1));
        assertEquals("DELETED", response.getRequestStatus().get(5));
        assertEquals("VOLUNTEER_NOT_FOUND", response.getRequestStatus().get(8));
        assertEquals("VOLUNTEER_REASSIGNMENT", response.getRequestStatus().get(9));

        assertEquals(Map.of(0, "LOW", 1, "MEDIUM", 2, "HIGH", 3, "CRITICAL"), response.getRequestPriority());
        assertEquals(Map.of(0, "IN_PERSON", 1, "REMOTE"), response.getRequestType());
        assertEquals(Map.of(0, "SELF", 1, "OTHER"), response.getRequestFor());
        assertEquals(Map.of(0, "NO", 1, "YES"), response.getRequestIsLeadVolunteer());
    }

    @Test
    void ordersValuesById() {
        // returned out of order on purpose
        when(requestStatusRepository.findAll()).thenReturn(List.of(
                status(8, "VOLUNTEER_NOT_FOUND"), status(0, "CREATED"), status(5, "DELETED"),
                status(2, "IN_PROGRESS")));
        when(requestPriorityRepository.findAll()).thenReturn(List.of());
        when(requestTypeRepository.findAll()).thenReturn(List.of());
        when(requestForRepository.findAll()).thenReturn(List.of());
        when(requestIsLeadVolunteerRepository.findAll()).thenReturn(List.of());

        EnumsResponse response = enumService.getAllEnums();

        assertEquals(List.of(0, 2, 5, 8), List.copyOf(response.getRequestStatus().keySet()));
    }

    @Test
    void emptyTablesProduceEmptyMapsRatherThanNulls() {
        when(requestStatusRepository.findAll()).thenReturn(List.of());
        when(requestPriorityRepository.findAll()).thenReturn(List.of());
        when(requestTypeRepository.findAll()).thenReturn(List.of());
        when(requestForRepository.findAll()).thenReturn(List.of());
        when(requestIsLeadVolunteerRepository.findAll()).thenReturn(List.of());

        EnumsResponse response = enumService.getAllEnums();

        assertEquals(0, response.getRequestStatus().size());
        assertEquals(0, response.getRequestIsLeadVolunteer().size());
    }
}
