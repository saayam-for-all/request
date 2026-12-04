package org.sfa.request.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.ReqAddInfo;
import org.sfa.request.repository.HelpCategoryRepository;
import org.sfa.request.repository.ReqAddInfoRepository;
import org.sfa.request.repository.RequestForRepository;
import org.sfa.request.repository.RequestGuestDetailsRepository;
import org.sfa.request.repository.RequestIsLeadVolunteerRepository;
import org.sfa.request.repository.RequestPriorityRepository;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.repository.RequestStatusRepository;
import org.sfa.request.repository.RequestTypeRepository;
import org.sfa.request.repository.UserRepository;
import org.sfa.request.repository.FraudRequestRepository;
import org.sfa.request.repository.VolunteerAssignedRepository;
import org.sfa.request.response.SaayamResponse;
import org.sfa.request.service.api.GeoSpatialService;
import org.sfa.request.service.api.NotificationLambdaService;
import org.sfa.request.service.api.SentimentService;
import org.sfa.request.service.api.StepFunctionService;
import org.sfa.request.service.api.UserLambdaService;
import org.springframework.context.MessageSource;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Service-layer tests for getAdditionalFieldsByRequestId: how req_add_info rows are
 * reconstructed into list fields, simple values, nested maps and split date-times.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GetAdditionalFieldsServiceTest {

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
    private static final String REQUEST_ID = "REQ-00-000-000-0001";

    @BeforeEach
    void setUp() {
        when(messageSource.getMessage(anyString(), any(), any(Locale.class))).thenReturn("message");
    }

    @Test
    void reconstructsListValueAndDateTimeFields() {
        when(requestRepository.existsById(REQUEST_ID)).thenReturn(true);
        when(reqAddInfoRepository.findByReqId(REQUEST_ID)).thenReturn(List.of(
                // returned out of order on purpose - the service sorts them
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("1.3.1.A").itemId("1.3.1.A.4").build(),
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("1.3.1.A").itemId("1.3.1.A.3").build(),
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("1.3.1.D").fieldValue("English").build(),
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("6.1.B").itemId("6.1.B.1")
                        .fieldValue("2026-04-10T10:00:00Z").build()
        ));

        SaayamResponse<Map<String, Object>> response =
                requestServiceImpl.getAdditionalFieldsByRequestId(REQUEST_ID, LOCALE);

        assertTrue(response.isSuccess());
        Map<String, Object> fields = response.getData();
        // list field: rows carry only an itemId, returned sorted
        assertEquals(List.of("1.3.1.A.3", "1.3.1.A.4"), fields.get("1.3.1.A"));
        // simple value field: a fieldValue with no itemId
        assertEquals("English", fields.get("1.3.1.D"));
        // date-time item: split into <itemId>_date and <itemId>_time
        assertEquals(Map.of("6.1.B.1_date", "2026-04-10", "6.1.B.1_time", "10:00"),
                fields.get("6.1.B"));
    }

    @Test
    void sortsNumericSegmentsNumerically() {
        when(requestRepository.existsById(REQUEST_ID)).thenReturn(true);
        when(reqAddInfoRepository.findByReqId(REQUEST_ID)).thenReturn(List.of(
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("3.4.A").itemId("3.4.A.11").build(),
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("3.4.A").itemId("3.4.A.2").build(),
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("3.4.A").itemId("3.4.A.10").build(),
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("3.4.A").itemId("3.4.A.1").build()
        ));

        Map<String, Object> fields =
                requestServiceImpl.getAdditionalFieldsByRequestId(REQUEST_ID, LOCALE).getData();

        assertEquals(List.of("3.4.A.1", "3.4.A.2", "3.4.A.10", "3.4.A.11"), fields.get("3.4.A"));
    }

    @Test
    void returnsEmptyMapWhenRequestHasNoAdditionalInfo() {
        when(requestRepository.existsById(REQUEST_ID)).thenReturn(true);
        when(reqAddInfoRepository.findByReqId(REQUEST_ID)).thenReturn(List.of());

        SaayamResponse<Map<String, Object>> response =
                requestServiceImpl.getAdditionalFieldsByRequestId(REQUEST_ID, LOCALE);

        assertTrue(response.isSuccess());
        assertTrue(response.getData().isEmpty());
    }

    @Test
    void unknownRequestThrowsNotFoundAndNeverQueriesAdditionalInfo() {
        when(requestRepository.existsById("REQ-00-000-000-9999")).thenReturn(false);

        assertThrows(NotFoundException.class,
                () -> requestServiceImpl.getAdditionalFieldsByRequestId("REQ-00-000-000-9999", LOCALE));

        verify(reqAddInfoRepository, never()).findByReqId(anyString());
    }
}
