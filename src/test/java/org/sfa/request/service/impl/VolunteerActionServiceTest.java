package org.sfa.request.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.sfa.request.dto.VolunteerRequestActionDTO;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.VolunteerAssigned;
import org.sfa.request.model.enums.RequestStatusEnum;
import org.sfa.request.repository.*;
import org.sfa.request.response.SaayamResponse;
import org.sfa.request.service.api.GeoSpatialService;
import org.sfa.request.service.api.NotificationLambdaService;
import org.sfa.request.service.api.SentimentService;
import org.sfa.request.service.api.StepFunctionService;
import org.sfa.request.service.api.UserLambdaService;
import org.springframework.context.MessageSource;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VolunteerActionServiceTest {

    @Mock private RequestRepository requestRepository;
    @Mock private RequestGuestDetailsRepository requestGuestDetailsRepository;
    @Mock private RequestStatusRepository requestStatusRepository;
    @Mock private RequestIsLeadVolunteerRepository requestIsLeadVolunteerRepository;
    @Mock private RequestPriorityRepository requestPriorityRepository;
    @Mock private RequestTypeRepository requestTypeRepository;
    @Mock private HelpCategoryRepository helpCategoryRepository;
    @Mock private RequestForRepository requestForRepository;
    @Mock private MessageSource messageSource;
    @Mock private ReqAddInfoRepository reqAddInfoRepository;
    @Mock private UserRepository userRepository;
    @Mock private UserLambdaService userLambdaService;
    @Mock private GeoSpatialService geoSpatialService;
    @Mock private NotificationLambdaService notificationLambdaService;
    @Mock private StepFunctionService stepFunctionService;
    @Mock private VolunteerAssignedRepository volunteerAssignedRepository;
    @Mock private FraudRequestRepository fraudRequestRepository;
    @Mock private SentimentService sentimentService;
    @Mock private S3Client s3Client;

    @InjectMocks
    private RequestServiceImpl requestServiceImpl;

    private static final Locale LOCALE = Locale.US;
    private static final String REQUEST_ID = "REQ-00-000-000-00001";
    private static final String VOLUNTEER = "SID-00-000-000-000-000-101";
    private static final String OTHER_VOLUNTEER = "SID-00-000-000-000-000-102";

    private VolunteerRequestActionDTO action(String requestId, String volunteerId, String action) {
        VolunteerRequestActionDTO dto = new VolunteerRequestActionDTO();
        dto.setRequestId(requestId);
        dto.setVolunteerId(volunteerId);
        dto.setAction(action);
        return dto;
    }

    private void claimResult(int updatedRows) {
        when(requestRepository.assignLeadVolunteerIfUnassigned(
                anyString(), anyString(), anyInt(), anyInt()))
                .thenReturn(updatedRows);
    }

    private void currentLead(String leadVolunteerId) {
        Request request = new Request();
        request.setRequestId(REQUEST_ID);
        request.setLeadVolunteerId(leadVolunteerId);
        when(requestRepository.findById(REQUEST_ID)).thenReturn(Optional.of(request));
    }

    @Test
    void firstAcceptBecomesLeadAndMovesMatchingToInProgress() {
        claimResult(1);

        SaayamResponse<String> response = requestServiceImpl.processVolunteerAction(
                action(REQUEST_ID, VOLUNTEER, "accept"), LOCALE);

        assertEquals("ACCEPTED", response.getData());
        verify(requestRepository).assignLeadVolunteerIfUnassigned(
                REQUEST_ID,
                VOLUNTEER,
                RequestStatusEnum.MATCHING_VOLUNTEER.getId(),
                RequestStatusEnum.IN_PROGRESS.getId());

        ArgumentCaptor<VolunteerAssigned> saved = ArgumentCaptor.forClass(VolunteerAssigned.class);
        verify(volunteerAssignedRepository).save(saved.capture());
        assertEquals(REQUEST_ID, saved.getValue().getRequestId());
        assertEquals(VOLUNTEER, saved.getValue().getVolunteerId());
        assertEquals("LEAD", saved.getValue().getVolunteerType());
    }

    @Test
    void acceptIsRejectedWhenAnotherVolunteerIsAlreadyLead() {
        claimResult(0);
        currentLead(OTHER_VOLUNTEER);

        assertThrows(ConflictException.class, () -> requestServiceImpl.processVolunteerAction(
                action(REQUEST_ID, VOLUNTEER, "ACCEPT"), LOCALE));

        verify(volunteerAssignedRepository, never()).save(any());
    }

    @Test
    void repeatAcceptBySameLeadSucceedsWithoutSavingAgain() {
        claimResult(0);
        currentLead(VOLUNTEER);

        SaayamResponse<String> response = requestServiceImpl.processVolunteerAction(
                action(REQUEST_ID, VOLUNTEER, "ACCEPT"), LOCALE);

        assertEquals("ACCEPTED", response.getData());
        verify(volunteerAssignedRepository, never()).save(any());
    }

    @Test
    void acceptIsRejectedWhenRequestDoesNotExist() {
        claimResult(0);
        when(requestRepository.findById(REQUEST_ID)).thenReturn(Optional.empty());

        assertThrows(ConflictException.class, () -> requestServiceImpl.processVolunteerAction(
                action(REQUEST_ID, VOLUNTEER, "ACCEPT"), LOCALE));

        verify(volunteerAssignedRepository, never()).save(any());
    }

    @Test
    void declineDoesNotTouchTheDatabase() {
        SaayamResponse<String> response = requestServiceImpl.processVolunteerAction(
                action(REQUEST_ID, VOLUNTEER, "DECLINE"), LOCALE);

        assertEquals("DECLINED", response.getData());
        verifyNoInteractions(requestRepository, volunteerAssignedRepository);
    }

    @Test
    void missingFieldOrUnknownActionIsInvalid() {
        assertThrows(InvalidRequestException.class, () -> requestServiceImpl.processVolunteerAction(
                action(REQUEST_ID, null, "ACCEPT"), LOCALE));
        assertThrows(InvalidRequestException.class, () -> requestServiceImpl.processVolunteerAction(
                action(REQUEST_ID, VOLUNTEER, "MAYBE"), LOCALE));

        verifyNoInteractions(requestRepository, volunteerAssignedRepository);
    }
}
