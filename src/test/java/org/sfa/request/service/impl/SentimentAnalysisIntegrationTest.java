package org.sfa.request.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.sfa.request.dto.*;
import org.sfa.request.model.entity.*;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The sentiment analysis gate in createRequest.
 *
 * A good request takes the normal path into `requests`. A flagged request is written to
 * `fraud_requests` with the sentiment code in ref_code, and must not reach the requests
 * table, the step function or volunteer matching.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SentimentAnalysisIntegrationTest {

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
    private static final String CREATOR = "SID-00-000-000-000-000-001";
    private static final String SUBJECT = "Need help";
    private static final String DESCRIPTION = "I'm feeling sad and there is no hope";

    @BeforeEach
    void setUp() {
        when(messageSource.getMessage(anyString(), any(), any(Locale.class)))
                .thenReturn("message");

        // The lookup rows createRequest resolves before the sentiment gate.
        RequestPriority priority = new RequestPriority();
        priority.setPriorityId(0);
        RequestType type = new RequestType();
        type.setRequestTypeId(1);          // REMOTE, so in-person matching is skipped
        RequestFor requestFor = new RequestFor();
        requestFor.setRequestForId(0);     // SELF, so no guest details are needed
        RequestStatus created = new RequestStatus();
        created.setRequestStatusId(RequestStatusEnum.CREATED.getId());
        RequestStatus matching = new RequestStatus();
        matching.setRequestStatusId(RequestStatusEnum.MATCHING_VOLUNTEER.getId());
        RequestIsLeadVolunteer isLead = new RequestIsLeadVolunteer();
        isLead.setReqIsleadId(0);
        HelpCategory category = new HelpCategory();
        category.setCatId("1.1");

        when(requestPriorityRepository.findById(0)).thenReturn(Optional.of(priority));
        when(requestTypeRepository.findById(1)).thenReturn(Optional.of(type));
        when(requestForRepository.findById(0)).thenReturn(Optional.of(requestFor));
        when(requestStatusRepository.findById(RequestStatusEnum.CREATED.getId()))
                .thenReturn(Optional.of(created));
        when(requestStatusRepository.findById(RequestStatusEnum.MATCHING_VOLUNTEER.getId()))
                .thenReturn(Optional.of(matching));
        when(requestIsLeadVolunteerRepository.findById(0)).thenReturn(Optional.of(isLead));
        when(helpCategoryRepository.findById("1.1")).thenReturn(Optional.of(category));

        when(fraudRequestRepository.save(any(FraudRequest.class)))
                .thenAnswer(inv -> {
                    FraudRequest f = inv.getArgument(0);
                    f.setRequestId("BREQ-000-000-000-0001");   // set by the DB trigger
                    return f;
                });
    }

    private RequestDTO dto() {
        RequestDTO dto = new RequestDTO();
        dto.setRequestSubject(SUBJECT);
        dto.setRequestDescription(DESCRIPTION);

        RequestPriorityDTO p = new RequestPriorityDTO();
        p.setRequestPriorityId(0);
        dto.setRequestPriority(p);

        RequestTypeDTO t = new RequestTypeDTO();
        t.setRequestTypeId(1);
        dto.setRequestType(t);

        RequestForDTO f = new RequestForDTO();
        f.setRequestForId(0);
        dto.setRequestFor(f);

        HelpCategoryDto c = new HelpCategoryDto();
        c.setCatId("1.1");
        dto.setHelpCategory(c);

        dto.setIsLeadVolunteer(0);
        return dto;
    }

    private void sentimentReturns(int code, boolean profanity, boolean depressive,
                                  boolean suicidal, boolean threatening) {
        when(sentimentService.analyse(SUBJECT, DESCRIPTION)).thenReturn(
                new SentimentResultDTO(code, profanity, depressive, suicidal, threatening));
    }

    private FraudRequest captureSavedFraudRequest() {
        ArgumentCaptor<FraudRequest> captor = ArgumentCaptor.forClass(FraudRequest.class);
        verify(fraudRequestRepository).save(captor.capture());
        return captor.getValue();
    }

    // ---------------- flagged requests ----------------

    @Test
    void profanityIsStoredInFraudRequestsWithCodeOne() {
        sentimentReturns(1, true, false, false, false);

        SaayamResponse<Request> response =
                requestServiceImpl.createRequest(CREATOR, dto(), LOCALE);

        FraudRequest saved = captureSavedFraudRequest();
        assertEquals(1, saved.getRefCode());
        assertEquals(CREATOR, saved.getRequestUserId());
        assertEquals(SUBJECT, saved.getRequestSubject());
        assertEquals(DESCRIPTION, saved.getRequestDescription());
        assertTrue(response.isSuccess());
    }

    @Test
    void depressiveContentIsStoredWithCodeTwo() {
        sentimentReturns(2, false, true, false, false);

        requestServiceImpl.createRequest(CREATOR, dto(), LOCALE);

        assertEquals(2, captureSavedFraudRequest().getRefCode());
    }

    @Test
    void threateningContentIsStoredWithCodeThree() {
        sentimentReturns(3, false, false, false, true);

        requestServiceImpl.createRequest(CREATOR, dto(), LOCALE);

        assertEquals(3, captureSavedFraudRequest().getRefCode());
    }

    /**
     * The whole point of the gate: a flagged request must leave no trace in the normal
     * flow - no row in `requests`, no step function, no volunteer matching.
     */
    @Test
    void flaggedRequestNeverTouchesTheNormalFlow() {
        sentimentReturns(2, false, true, false, false);

        requestServiceImpl.createRequest(CREATOR, dto(), LOCALE);

        verifyNoInteractions(requestRepository);
        verifyNoInteractions(stepFunctionService);
        verifyNoInteractions(geoSpatialService);
        verifyNoInteractions(notificationLambdaService);
    }

    /**
     * A good request is created directly as MATCHING_VOLUNTEER, but a flagged one is
     * never routed to a volunteer, so it stays CREATED.
     */
    @Test
    void flaggedRequestIsMarkedCreatedAndNotYetEmergencyAlerted() {
        sentimentReturns(3, false, false, false, true);

        requestServiceImpl.createRequest(CREATOR, dto(), LOCALE);

        FraudRequest saved = captureSavedFraudRequest();
        assertEquals(RequestStatusEnum.CREATED.getId(),
                saved.getRequestStatus().getRequestStatusId());
        assertEquals(Boolean.FALSE, saved.getIsEmergencyAlerted());
        assertNotNull(saved.getSubmittedAt());
    }

    @Test
    void flaggedResponseCarriesNoRequestBody() {
        sentimentReturns(1, true, false, false, false);

        SaayamResponse<Request> response =
                requestServiceImpl.createRequest(CREATOR, dto(), LOCALE);

        // data is null: there is no Request row to return, only the BREQ id in the message
        assertNull(response.getData());
        assertTrue(response.isSuccess());
    }

    // ---------------- good requests ----------------

    @Test
    void goodRequestIsNotWrittenToFraudRequests() {
        sentimentReturns(0, false, false, false, false);
        when(userRepository.findTimeZoneByUserId(CREATOR)).thenReturn(Optional.of("UTC"));
        when(requestRepository.save(any(Request.class))).thenAnswer(inv -> {
            Request r = inv.getArgument(0);
            r.setRequestId("REQ-000-000-000-0001");
            return r;
        });

        requestServiceImpl.createRequest(CREATOR, dto(), LOCALE);

        verify(fraudRequestRepository, never()).save(any(FraudRequest.class));
        verify(requestRepository).save(any(Request.class));
    }

    @Test
    void theSubjectAndDescriptionAreWhatGetsAnalysed() {
        sentimentReturns(1, true, false, false, false);

        requestServiceImpl.createRequest(CREATOR, dto(), LOCALE);

        verify(sentimentService).analyse(SUBJECT, DESCRIPTION);
    }
}
