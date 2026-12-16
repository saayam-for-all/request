package org.sfa.request.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sfa.request.dto.MatchVolunteersResultDTO;
import org.sfa.request.dto.notification.NotificationChannel;
import org.sfa.request.dto.notification.NotificationRecipient;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.HelpCategory;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.RequestIsLeadVolunteer;
import org.sfa.request.model.entity.RequestStatus;
import org.sfa.request.model.entity.RequestType;
import org.sfa.request.model.entity.VolunteerAssigned;
import org.sfa.request.model.enums.MatchingRoute;
import org.sfa.request.model.enums.RequestStatusEnum;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.repository.VolunteerAssignedRepository;
import org.sfa.request.service.api.VolunteerMatchService;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Issue #94: the two matching steps the Step Function runs. */
class MatchingWorkflowServiceImplTest {

    private static final String REQUEST_ID = "REQ-1";
    private static final String CREATOR = "SID-CREATOR";
    private static final String BENEFICIARY = "SID-BENEFICIARY";

    private RequestRepository requests;
    private VolunteerAssignedRepository assignments;
    private VolunteerMatchService matcher;
    private MatchingWorkflowServiceImpl service;

    @BeforeEach
    void setUp() {
        requests = mock(RequestRepository.class);
        assignments = mock(VolunteerAssignedRepository.class);
        matcher = mock(VolunteerMatchService.class);
        service = new MatchingWorkflowServiceImpl(requests, assignments, matcher, 3);
    }

    @Test
    void returnsTheRouteRequestDetailsAndEachVolunteerOnce() {
        givenRequest("NO", true, "IN_PERSON");
        when(matcher.resolveMatchedVolunteerRecipients(any())).thenReturn(List.of(
                new NotificationRecipient("VOL-1", NotificationChannel.IN_APP, null),
                new NotificationRecipient("VOL-1", NotificationChannel.EMAIL, "vol1@example.org"),
                new NotificationRecipient("VOL-2", NotificationChannel.IN_APP, null)));

        MatchVolunteersResultDTO result = service.matchVolunteers(REQUEST_ID);

        assertEquals(new MatchVolunteersResultDTO(MatchingRoute.CALAMITY, REQUEST_ID, CREATOR,
                "Subject", "Description", "4.3.1", List.of("VOL-1", "VOL-2")), result);
    }

    @Test
    void neverAsksTheCreatorOrThePersonBeingHelped() {
        givenRequest("NO", false, "IN_PERSON");
        givenMatches(BENEFICIARY, CREATOR, "VOL-1");

        assertEquals(List.of("VOL-1"), service.matchVolunteers(REQUEST_ID).volunteerIds());
    }

    @Test
    void capsTheNumberOfVolunteersAndKeepsTheirOrder() {
        givenRequest("NO", false, "REMOTE");
        givenMatches("VOL-4", "VOL-1", "VOL-3", "VOL-2");

        assertEquals(List.of("VOL-4", "VOL-1", "VOL-3"), service.matchVolunteers(REQUEST_ID).volunteerIds());
    }

    @Test
    void matchingNeverWritesAnAssignment() {
        givenRequest("YES", false, "IN_PERSON");

        assertEquals(MatchingRoute.SELF_LEAD, service.matchVolunteers(REQUEST_ID).route());
        verify(assignments, never()).save(any());
    }

    @Test
    void selfLeadSavesTheCreatorAsLead() {
        givenRequest("YES", false, "IN_PERSON");

        assertEquals(CREATOR, service.assignSelfLead(REQUEST_ID));

        ArgumentCaptor<VolunteerAssigned> saved = ArgumentCaptor.forClass(VolunteerAssigned.class);
        verify(assignments).save(saved.capture());
        assertEquals(REQUEST_ID, saved.getValue().getRequestId());
        assertEquals(CREATOR, saved.getValue().getVolunteerId());
        assertEquals("LEAD", saved.getValue().getVolunteerType());
    }

    @Test
    void selfLeadRunTwiceSavesNothingTheSecondTime() {
        givenRequest("YES", false, "IN_PERSON");
        givenLead(CREATOR);

        assertEquals(CREATOR, service.assignSelfLead(REQUEST_ID));
        verify(assignments, never()).save(any());
    }

    @Test
    void selfLeadDoesNotReplaceAnotherLead() {
        givenRequest("YES", false, "IN_PERSON");
        givenLead("SID-SOMEONE-ELSE");

        assertThrows(ConflictException.class, () -> service.assignSelfLead(REQUEST_ID));
        verify(assignments, never()).save(any());
    }

    @Test
    void selfLeadIsRefusedWhenTheCreatorIsNotTheLead() {
        givenRequest("NO", false, "IN_PERSON");

        assertThrows(InvalidRequestException.class, () -> service.assignSelfLead(REQUEST_ID));
        verify(assignments, never()).save(any());
    }

    @Test
    void unknownOrMissingRequestFailsTheStep() {
        assertThrows(NotFoundException.class, () -> service.matchVolunteers("REQ-UNKNOWN"));
        assertThrows(InvalidRequestException.class, () -> service.matchVolunteers(" "));
    }

    /** The state diagram only lets matching start from Created or MatchingVolunteer. */
    @Test
    void onlyRequestsWaitingForAVolunteerAreMatched() {
        for (RequestStatusEnum status : RequestStatusEnum.values()) {
            givenRequest("NO", false, "REMOTE", status);
            if (status == RequestStatusEnum.CREATED || status == RequestStatusEnum.MATCHING_VOLUNTEER) {
                assertEquals(MatchingRoute.REMOTE, service.matchVolunteers(REQUEST_ID).route());
            } else {
                assertThrows(ConflictException.class, () -> service.matchVolunteers(REQUEST_ID), status.name());
            }
        }
    }

    @Test
    void selfLeadIsNotSavedOnADeletedRequest() {
        givenRequest("YES", false, "IN_PERSON", RequestStatusEnum.DELETED);

        assertThrows(ConflictException.class, () -> service.assignSelfLead(REQUEST_ID));
        verify(assignments, never()).save(any());
        verifyNoInteractions(matcher);
    }

    @Test
    void selfLeadRetrySucceedsAfterTheRequestIsInProgress() {
        givenRequest("YES", false, "IN_PERSON", RequestStatusEnum.IN_PROGRESS);
        givenLead(CREATOR);

        assertEquals(CREATOR, service.assignSelfLead(REQUEST_ID));
        verify(assignments, never()).save(any());
    }

    private void givenMatches(String... ids) {
        when(matcher.resolveMatchedVolunteerRecipients(any())).thenReturn(Arrays.stream(ids)
                .map(id -> new NotificationRecipient(id, NotificationChannel.IN_APP, null)).toList());
    }

    private void givenLead(String volunteerId) {
        when(assignments.findByRequestId(REQUEST_ID)).thenReturn(List.of(VolunteerAssigned.builder()
                .requestId(REQUEST_ID).volunteerId(volunteerId).volunteerType("LEAD").build()));
    }

    private void givenRequest(String lead, boolean calamity, String typeName) {
        givenRequest(lead, calamity, typeName, RequestStatusEnum.MATCHING_VOLUNTEER);
    }

    private void givenRequest(String lead, boolean calamity, String typeName, RequestStatusEnum statusEnum) {
        RequestStatus status = new RequestStatus();
        status.setRequestStatusId(statusEnum.getId());
        RequestIsLeadVolunteer isLead = new RequestIsLeadVolunteer();
        isLead.setReqIslead(lead);
        RequestType type = new RequestType();
        type.setType(typeName);
        HelpCategory category = new HelpCategory();
        category.setCatId("4.3.1");

        Request request = new Request();
        request.setRequestId(REQUEST_ID);
        request.setCreatorId(CREATOR);
        request.setBeneficiaryId(BENEFICIARY);
        request.setIsLeadVolunteer(isLead);
        request.setIsCalamity(calamity);
        request.setRequestType(type);
        request.setRequestStatus(status);
        request.setHelpCategory(category);
        request.setRequestSubject("Subject");
        request.setRequestDescription("Description");
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(request));
    }
}
