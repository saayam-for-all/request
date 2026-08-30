package org.sfa.request.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.sfa.request.dto.HelpCategoryDto;
import org.sfa.request.dto.RequestDTO;
import org.sfa.request.dto.RequestForDTO;
import org.sfa.request.dto.RequestPriorityDTO;
import org.sfa.request.dto.RequestTypeDTO;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.HelpCategory;
import org.sfa.request.model.entity.ReqAddInfo;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.RequestFor;
import org.sfa.request.model.entity.RequestIsLeadVolunteer;
import org.sfa.request.model.entity.RequestPriority;
import org.sfa.request.model.entity.RequestStatus;
import org.sfa.request.model.entity.RequestType;
import org.sfa.request.model.enums.RequestStatusEnum;
import org.sfa.request.repository.HelpCategoryRepository;
import org.sfa.request.repository.ReqAddInfoRepository;
import org.sfa.request.repository.RequestForRepository;
import org.sfa.request.repository.RequestIsLeadVolunteerRepository;
import org.sfa.request.repository.RequestPriorityRepository;
import org.sfa.request.repository.RequestRepository;
import org.sfa.request.repository.RequestStatusRepository;
import org.sfa.request.repository.RequestTypeRepository;
import org.sfa.request.repository.UserRepository;
import org.sfa.request.response.SaayamResponse;
import org.springframework.context.MessageSource;
import software.amazon.awssdk.services.s3.S3Client;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Service-layer tests for createRequest, getAdditionalFieldsByRequestId and deleteRequest.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequestServiceImplTest {

    @Mock
    private RequestRepository requestRepository;
    @Mock
    private RequestStatusRepository requestStatusRepository;
    @Mock
    private RequestIsLeadVolunteerRepository requestIsLeadVolunteerRepository;
    @Mock
    private RequestPriorityRepository requestPriorityRepository;
    @Mock
    private RequestTypeRepository requestTypeRepository;
    @Mock
    private HelpCategoryRepository helpCategoryRepository;
    @Mock
    private RequestForRepository requestForRepository;
    @Mock
    private MessageSource messageSource;
    @Mock
    private ReqAddInfoRepository reqAddInfoRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private S3Client s3Client;

    @InjectMocks
    private RequestServiceImpl requestServiceImpl;

    private static final Locale LOCALE = Locale.US;
    private static final String REQUEST_ID = "REQ-00-000-000-0001";
    private static final String REQUESTER = "SID-00-000-000-000-000-001";

    @BeforeEach
    void setUp() {
        when(messageSource.getMessage(anyString(), any(), any(Locale.class))).thenReturn("message");
    }

    // ---------------- helpers ----------------

    private RequestStatus status(int id, String name) {
        RequestStatus requestStatus = new RequestStatus();
        requestStatus.setRequestStatusId(id);
        requestStatus.setStatus(name);
        return requestStatus;
    }

    private Request existingRequest(int statusId, String statusName) {
        Request request = new Request();
        request.setRequestId(REQUEST_ID);
        request.setRequesterId(REQUESTER);
        request.setRequestStatus(status(statusId, statusName));
        return request;
    }

    private RequestDTO validRequestDto() {
        RequestDTO dto = new RequestDTO();
        dto.setRequesterId(REQUESTER);
        dto.setRequestSubject("Need groceries");
        dto.setRequestDescription("Need help getting groceries");
        dto.setRequestLocation("San Jose, CA");
        dto.setIsCalamity(false);
        dto.setIsLeadVolunteer(0);
        dto.setRequestPriority(new RequestPriorityDTO(2));
        dto.setRequestType(new RequestTypeDTO(1));
        dto.setRequestFor(new RequestForDTO(1));
        HelpCategoryDto category = new HelpCategoryDto();
        category.setCatId("1.3.1");
        dto.setHelpCategory(category);
        return dto;
    }

    private void mockEnumLookups() {
        RequestPriority priority = new RequestPriority();
        priority.setPriorityId(2);
        when(requestPriorityRepository.findById(2)).thenReturn(Optional.of(priority));

        RequestType type = new RequestType();
        type.setRequestTypeId(1);
        when(requestTypeRepository.findById(1)).thenReturn(Optional.of(type));

        when(helpCategoryRepository.findById("1.3.1"))
                .thenReturn(Optional.of(HelpCategory.builder().catId("1.3.1").build()));

        RequestFor requestFor = new RequestFor();
        requestFor.setRequestForId(1);
        when(requestForRepository.findById(1)).thenReturn(Optional.of(requestFor));

        when(requestStatusRepository.findById(RequestStatusEnum.CREATED.getId()))
                .thenReturn(Optional.of(status(RequestStatusEnum.CREATED.getId(), "CREATED")));

        RequestIsLeadVolunteer lead = new RequestIsLeadVolunteer();
        lead.setReqIsleadId(0);
        when(requestIsLeadVolunteerRepository.findById(0)).thenReturn(Optional.of(lead));

        when(userRepository.findTimeZoneByUserId(anyString())).thenReturn(Optional.of("UTC"));
    }

    private void stubSaveReturningId() {
        when(requestRepository.save(any(Request.class))).thenAnswer(invocation -> {
            Request saved = invocation.getArgument(0);
            saved.setRequestId(REQUEST_ID);
            return saved;
        });
    }

    // ---------------- createRequest ----------------

    @Test
    void createRequest_savesRequestAndReturnsCreated() {
        mockEnumLookups();
        stubSaveReturningId();

        SaayamResponse<Request> response =
                requestServiceImpl.createRequest(REQUESTER, validRequestDto(), LOCALE);

        assertTrue(response.isSuccess());
        assertNotNull(response.getData());
        assertEquals(REQUEST_ID, response.getData().getRequestId());
        verify(requestRepository).save(any(Request.class));
        verify(reqAddInfoRepository, never()).save(any(ReqAddInfo.class));
    }

    @Test
    void createRequest_withAdditionalFields_insertsOneRowPerValue() {
        mockEnumLookups();
        stubSaveReturningId();

        RequestDTO dto = validRequestDto();
        Map<String, Object> additional = new LinkedHashMap<>();
        additional.put("1.3.1.A", List.of("1.3.1.A.3", "1.3.1.A.4")); // list -> two rows
        additional.put("1.3.1.D", "English");                         // value -> one row
        dto.setAdditionalFields(additional);

        SaayamResponse<Request> response = requestServiceImpl.createRequest(REQUESTER, dto, LOCALE);

        assertTrue(response.isSuccess());
        verify(reqAddInfoRepository, times(3)).save(any(ReqAddInfo.class));
    }

    @Test
    void createRequest_blankRequesterId_throwsInvalidRequestException() {
        assertThrows(InvalidRequestException.class,
                () -> requestServiceImpl.createRequest("  ", validRequestDto(), LOCALE));
        verify(requestRepository, never()).save(any(Request.class));
    }

    // ---------------- getAdditionalFieldsByRequestId ----------------

    @Test
    void getAdditionalFieldsByRequestId_reconstructsFieldTypes() {
        when(requestRepository.existsById(REQUEST_ID)).thenReturn(true);

        List<ReqAddInfo> rows = List.of(
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("1.3.1.A").itemId("1.3.1.A.4").build(),
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("1.3.1.A").itemId("1.3.1.A.3").build(),
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("1.3.1.D").fieldValue("English").build(),
                ReqAddInfo.builder().reqId(REQUEST_ID).fieldId("6.1.B").itemId("6.1.B.1")
                        .fieldValue("2026-04-10T10:00:00Z").build()
        );
        when(reqAddInfoRepository.findByReqId(REQUEST_ID)).thenReturn(rows);

        SaayamResponse<Map<String, Object>> response =
                requestServiceImpl.getAdditionalFieldsByRequestId(REQUEST_ID, LOCALE);

        assertTrue(response.isSuccess());
        Map<String, Object> fields = response.getData();
        // list field: rows carry itemId only, and come back sorted even though the
        // repository returned them out of order
        assertEquals(List.of("1.3.1.A.3", "1.3.1.A.4"), fields.get("1.3.1.A"));
        // simple value field: fieldValue with no itemId
        assertEquals("English", fields.get("1.3.1.D"));
        // date-time item: split into <itemId>_date and <itemId>_time
        assertEquals(Map.of("6.1.B.1_date", "2026-04-10", "6.1.B.1_time", "10:00"),
                fields.get("6.1.B"));
    }

    @Test
    void getAdditionalFieldsByRequestId_sortsNumericSegmentsNumerically() {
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
    void getAdditionalFieldsByRequestId_requestNotFound_throwsNotFoundException() {
        when(requestRepository.existsById("REQ-00-000-000-9999")).thenReturn(false);

        assertThrows(NotFoundException.class,
                () -> requestServiceImpl.getAdditionalFieldsByRequestId("REQ-00-000-000-9999", LOCALE));

        verify(reqAddInfoRepository, never()).findByReqId(any());
    }

    // ---------------- deleteRequest ----------------

    @Test
    void deleteRequest_marksRequestDeletedAndStoresReason() {
        when(requestRepository.findByRequestIdAndRequesterIdIncludingDeleted(REQUEST_ID, REQUESTER))
                .thenReturn(Optional.of(existingRequest(RequestStatusEnum.CREATED.getId(), "CREATED")));
        when(requestStatusRepository.findById(RequestStatusEnum.DELETED.getId()))
                .thenReturn(Optional.of(status(RequestStatusEnum.DELETED.getId(), "DELETED")));

        SaayamResponse<Void> response =
                requestServiceImpl.deleteRequest(REQUESTER, REQUEST_ID, "Duplicate request", LOCALE);

        assertTrue(response.isSuccess());
        verify(requestRepository).save(argThat(saved ->
                saved.getRequestStatus().getRequestStatusId() == RequestStatusEnum.DELETED.getId()
                        && "Duplicate request".equals(saved.getDeletionReason())
                        && saved.getLastUpdatedAt() != null));
    }

    @Test
    void deleteRequest_neverRemovesTheRow() {
        when(requestRepository.findByRequestIdAndRequesterIdIncludingDeleted(REQUEST_ID, REQUESTER))
                .thenReturn(Optional.of(existingRequest(RequestStatusEnum.CREATED.getId(), "CREATED")));
        when(requestStatusRepository.findById(RequestStatusEnum.DELETED.getId()))
                .thenReturn(Optional.of(status(RequestStatusEnum.DELETED.getId(), "DELETED")));

        requestServiceImpl.deleteRequest(REQUESTER, REQUEST_ID, "No longer needed", LOCALE);

        verify(requestRepository, never()).delete(any(Request.class));
        verify(requestRepository, never()).deleteById(anyString());
    }

    @Test
    void deleteRequest_alreadyDeleted_throwsConflictException() {
        when(requestRepository.findByRequestIdAndRequesterIdIncludingDeleted(REQUEST_ID, REQUESTER))
                .thenReturn(Optional.of(existingRequest(RequestStatusEnum.DELETED.getId(), "DELETED")));

        assertThrows(ConflictException.class,
                () -> requestServiceImpl.deleteRequest(REQUESTER, REQUEST_ID, "Duplicate", LOCALE));
        verify(requestRepository, never()).save(any(Request.class));
    }

    @Test
    void deleteRequest_unknownRequest_throwsNotFoundException() {
        when(requestRepository.findByRequestIdAndRequesterIdIncludingDeleted("REQ-00-000-000-9999", REQUESTER))
                .thenReturn(Optional.empty());

        assertThrows(NotFoundException.class,
                () -> requestServiceImpl.deleteRequest(REQUESTER, "REQ-00-000-000-9999", "Duplicate", LOCALE));
        verify(requestRepository, never()).save(any(Request.class));
    }

    @Test
    void deleteRequest_blankReason_throwsInvalidRequestException() {
        assertThrows(InvalidRequestException.class,
                () -> requestServiceImpl.deleteRequest(REQUESTER, REQUEST_ID, "   ", LOCALE));
        verify(requestRepository, never())
                .findByRequestIdAndRequesterIdIncludingDeleted(anyString(), anyString());
    }

    @Test
    void deleteRequest_blankRequestId_throwsInvalidRequestException() {
        assertThrows(InvalidRequestException.class,
                () -> requestServiceImpl.deleteRequest(REQUESTER, "  ", "Duplicate", LOCALE));
        verify(requestRepository, never()).save(any(Request.class));
    }

    @Test
    void deleteRequest_blankRequesterId_throwsInvalidRequestException() {
        assertThrows(InvalidRequestException.class,
                () -> requestServiceImpl.deleteRequest("  ", REQUEST_ID, "Duplicate", LOCALE));
        verify(requestRepository, never()).save(any(Request.class));
    }

    @Test
    void deleteRequest_requestOwnedBySomebodyElse_throwsNotFoundAndDoesNotDelete() {
        // the requester-scoped lookup finds nothing when the request belongs to another user
        when(requestRepository.findByRequestIdAndRequesterIdIncludingDeleted(REQUEST_ID, "SID-00-000-000-000-000-999"))
                .thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> requestServiceImpl.deleteRequest(
                "SID-00-000-000-000-000-999", REQUEST_ID, "Not mine", LOCALE));

        verify(requestRepository, never()).save(any(Request.class));
        verify(requestRepository, never()).delete(any(Request.class));
    }
}
