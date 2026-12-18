package org.sfa.request.service.impl;

import org.sfa.request.constant.SaayamStatusCode;
import org.sfa.request.dto.GuestDetailsDTO;
import org.sfa.request.dto.ReqAddInfoDTO;
import org.sfa.request.dto.RequestUpdateDTO;
import org.sfa.request.dto.AdminRequestDTO;
import org.sfa.request.service.api.UserLambdaService;
import org.sfa.request.model.enums.RequestForEnum;
import org.sfa.request.response.PagedResponse;
import org.sfa.request.dto.RequestDTO;
import org.sfa.request.dto.GetHelpRequestsDTO;
import org.sfa.request.exception.types.ConflictException;
import org.sfa.request.exception.types.EnumUnspecifiedException;
import org.sfa.request.exception.types.InvalidRequestException;
import org.sfa.request.exception.types.NotFoundException;
import org.sfa.request.model.entity.*;
import org.sfa.request.model.enums.RequestStatusEnum;
import org.sfa.request.repository.*;
import org.sfa.request.model.enums.RequestTypeEnum;
import org.sfa.request.response.SaayamResponse;
import lombok.RequiredArgsConstructor;
import org.sfa.request.service.api.RequestService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.sfa.request.dto.NearestVolunteerDto;
import org.sfa.request.dto.StepFunctionInputDTO;
import org.sfa.request.dto.UpdateVolunteerLocationResponse;
import org.sfa.request.service.api.GeoSpatialService;
import org.sfa.request.service.api.NotificationLambdaService;
import org.sfa.request.service.api.StepFunctionService;
import org.sfa.request.service.api.SentimentService;
import org.sfa.request.dto.SentimentResultDTO;


import java.io.File;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.beans.factory.annotation.Value;
import lombok.extern.slf4j.Slf4j;
import org.sfa.request.dto.FileAttachmentDTO;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;


import org.sfa.request.dto.VolunteerRequestActionDTO;
import org.sfa.request.model.entity.VolunteerAssigned;

/**
 * ClassName: RequestServiceImpl
 * Package: org.sfa.request.service.impl
 * Description:
 *
 * This class implements the RequestService interface, providing business logic
 * for handling various operations related to requests in the Saayam For All system.
 * It manages the creation, retrieval, updating, deletion, cancellation, and resumption
 * of requests. The class utilizes various repositories to interact with the database
 * and applies transactional management to ensure data consistency. It also handles
 * validation of request details, such as priority, type, category, and status.
 *
 * Key functionalities include:
 * - Creating new requests and saving them to the database.
 * - Retrieving existing requests by ID, including both active and deleted ones.
 * - Updating existing requests with new details, while handling specific constraints like
 *   preventing updates to canceled requests.
 * - Deleting requests by marking them as deleted rather than physically removing them
 *   from the database.
 * - Canceling requests, changing their status to 'Cancelled'.
 * - Resuming requests that were previously canceled, reverting their status to 'Created'.
 *
 * This class ensures proper exception handling by throwing specific exceptions
 * like NotFoundException, InvalidRequestException, ConflictException, and EnumUnspecifiedException
 * based on various validation and business logic scenarios. It also utilizes a MessageSource
 * for internationalization, providing localized success and error messages.
 *
 * @author Shariq
 * Create 2025/11/1 23:38
 * @version 2.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RequestServiceImpl implements RequestService {

    private static final Logger logger = LoggerFactory.getLogger(RequestServiceImpl.class);

    private final RequestRepository requestRepository;
    private final RequestGuestDetailsRepository requestGuestDetailsRepository;
    private final RequestStatusRepository requestStatusRepository;
    private final RequestIsLeadVolunteerRepository requestIsLeadVolunteerRepository;
    private final RequestPriorityRepository requestPriorityRepository;
    private final RequestTypeRepository requestTypeRepository;
    private final HelpCategoryRepository helpCategoryRepository;
    private final RequestForRepository requestForRepository;
    private final MessageSource messageSource;
    private final ReqAddInfoRepository reqAddInfoRepository;
    private final UserRepository userRepository;
    private final UserLambdaService userLambdaService;
    private final GeoSpatialService geoSpatialService;
    private final NotificationLambdaService notificationLambdaService;
    private final StepFunctionService stepFunctionService;
    private final VolunteerAssignedRepository volunteerAssignedRepository;
    private final FraudRequestRepository fraudRequestRepository;
    private final SentimentService sentimentService;

    private final S3Client s3Client;
    @Value("${saayam.s3.buckets.usPrivate}")
    private String bucket;

    @Value("${saayam.s3.maxBytes}")
    private long maxBytes;

    @Value("${saayam.s3.allowedMime}")
    private String allowedMimeCsv;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    @Transactional
    public SaayamResponse<Request> createRequest(String requesterId, RequestDTO requestDTO, Locale locale) {
        if (requesterId == null || requesterId.isBlank()) {
            throw new InvalidRequestException(
                    messageSource.getMessage("error.missingRequesterId", null, locale)
            );
        }

        // Attachments are validated up front, before any database write and before the
        // first S3 putObject. S3 writes are not transactional: validating inside the
        // upload loop meant a file rejected halfway through a batch left the files
        // already uploaded orphaned in the bucket, with no request pointing at them.
        List<ValidatedFile> validatedFiles =
                (requestDTO.getFiles() == null || requestDTO.getFiles().isEmpty())
                        ? List.of()
                        : validateAttachments(requestDTO.getFiles(), 0);

        validateEnumIds(requestDTO, locale);

        //String userTimezone = getUserTimezone(requesterId);
        //logger.info("User timezone for {}: {}", requesterId, userTimezone);

        RequestPriority requestPriority = getRequestPriority(requestDTO.getRequestPriority().getRequestPriorityId(), locale);
        RequestType requestType = getRequestType(requestDTO.getRequestType().getRequestTypeId(), locale);
        HelpCategory helpCategory = getHelpCategory(requestDTO.getHelpCategory().getCatId(), locale);
        RequestFor requestFor = getRequestFor(requestDTO.getRequestFor().getRequestForId(), locale);
        // A new request goes straight to MATCHING_VOLUNTEER: volunteer matching begins
        // as soon as it is created, so CREATED was never a state anyone observed.
        RequestStatus requestStatus =
                getRequestStatus(RequestStatusEnum.MATCHING_VOLUNTEER.getId(), locale);
        RequestIsLeadVolunteer isLeadVolunteer = getIsLeadVolunteer(requestDTO.getIsLeadVolunteer(), locale);

        String creatorId = requesterId;
        String beneficiaryId = requesterId;

        if (requestFor.getRequestForId()
                == RequestForEnum.OTHER.getId()) {

            if (requestDTO.getGuestDetails() == null) {
                throw new InvalidRequestException(
                        "Guest details are required when request is for OTHER"
                );
            }

            logger.info(
                    "Request is for OTHER. Resolving beneficiary SID..."
            );

            beneficiaryId =
                    userLambdaService.getOrCreateUser(
                            requestDTO
                    );

            logger.info(
                    "Resolved creatorId={}, beneficiaryId={}",
                    creatorId,
                    beneficiaryId
            );
        }

        // Sentiment analysis gate. A flagged request is written to fraud_requests by
        // sentimentAnalysisIntegration and never reaches the normal flow below, so no
        // row lands in `requests`, no attachment is uploaded and no matching starts.
        Optional<SaayamResponse<Request>> flagged = sentimentAnalysisIntegration(
                creatorId, beneficiaryId, requestDTO, requestPriority, requestType,
                helpCategory, requestFor, requestStatus, isLeadVolunteer, locale);

        if (flagged.isPresent()) {
            return flagged.get();
        }

        String userTimezone =
                getUserTimezone(beneficiaryId);

        logger.info(
            "User timezone for beneficiary {}: {}",
            beneficiaryId,
            userTimezone
        );

        Request request = buildRequest(
                creatorId,
                beneficiaryId,
                requestDTO,
                requestPriority,
                requestType,
                helpCategory,
                requestFor,
                requestStatus,
                isLeadVolunteer
        );
        try {
            Request savedRequest = withRetry("insertHelpRequest", 3, () ->
                    requestRepository.save(request)
            );

            if (requestFor.getRequestForId() == 1 && requestDTO.getGuestDetails() != null) {
                GuestDetailsDTO guestDTO = requestDTO.getGuestDetails();

                RequestGuestDetails guestDetails = RequestGuestDetails.builder()
                        .requestId(savedRequest.getRequestId())
                        .userId(beneficiaryId)
                        .reqFname(guestDTO.getReqFname())
                        .reqLname(guestDTO.getReqLname())
                        .reqEmail(guestDTO.getReqEmail())
                        .reqPhone(guestDTO.getReqPhone())
                        .reqAge(guestDTO.getReqAge())
                        .reqGender(guestDTO.getReqGender())
                        .reqPrefLang(guestDTO.getReqPrefLang())
                        .build();

                withRetry("insertGuestDetails", 3, () -> {
                    requestGuestDetailsRepository.save(guestDetails);
                    return null;
                });

            }

            if (requestDTO.getAdditionalFields() != null
                    && !requestDTO.getAdditionalFields().isEmpty()) {
                withRetry("insertAdditionalFields", 3, () -> {
                    insertAdditionalInfo(savedRequest.getRequestId(),
                            requestDTO.getAdditionalFields(),
                            userTimezone);  // ← add this
                    return null;
                });
            }
            if (!validatedFiles.isEmpty()) {
                withRetry("uploadAttachmentsOnCreate", 3, () -> {
                    uploadValidatedFiles(savedRequest, Collections.emptyList(), validatedFiles);
                    return null;
                });
            }

            handleInPersonVolunteerMatching(savedRequest, requestDTO);
            logger.info("Created request with ID: {}", savedRequest.getRequestId());
            String message = messageSource.getMessage("success.requestCreated", new Object[]{savedRequest.getRequestId()}, locale);
            return SaayamResponse.success(SaayamStatusCode.REQUEST_CREATED, message, savedRequest);
        } catch (InvalidRequestException e) {
            // rethrow directly — don't wrap in RuntimeException
            logger.error("Invalid request in createRequest: {}", e.getMessage());
            throw e;
        } catch (DataIntegrityViolationException e) {
            logger.error("Data integrity violation: {}", e.getMessage());
            throw new InvalidRequestException(
                    "Invalid field value — one or more item IDs do not exist in the system"
            );
        } catch (Exception e) {
        logger.error("createRequest failed after all retries: {}", e.getMessage());
        throw new RuntimeException(e.getMessage(), e);
    }
        }

    @Override
    @Transactional(readOnly = true)
    public SaayamResponse<Request> getRequestById(String creatorId, String requestId, Locale locale) {
        Request request = findActiveRequest(creatorId, requestId, locale);
        logger.info("Retrieved request with ID: {}", requestId);
        String message = messageSource.getMessage("success.requestFound", new Object[]{requestId}, locale);
        return SaayamResponse.success(SaayamStatusCode.SUCCESS, message, request);
    }

    @Override
    @Transactional(readOnly = true)
    public SaayamResponse<PagedResponse<Request>> getRequests(String creatorId, Pageable pageable, Locale locale) {
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : Sort.by(Sort.Direction.DESC, "requestId");
        Pageable sortedPageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
        Page<Request> requests = requestRepository.findAllActiveByCreatorId(creatorId, RequestStatusEnum.DELETED.getId(), sortedPageable);

        PagedResponse<Request> pagedResponse = new PagedResponse<>(requests);

        logger.info("Retrieved {} requests for requester ID: {}", requests.getContent().size(), creatorId);
        String message = messageSource.getMessage("success.requestsRetrieved", null, locale);
        return SaayamResponse.success(SaayamStatusCode.SUCCESS, message, pagedResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public SaayamResponse<PagedResponse<GetHelpRequestsDTO>> getAllHelpRequests(Pageable pageable, Locale locale) {
        Page<GetHelpRequestsDTO> requests =
                requestRepository.findAllHelpRequests(
                        RequestStatusEnum.DELETED.getId(),
                        pageable
                );

        PagedResponse<GetHelpRequestsDTO> pagedResponse =
                new PagedResponse<>(requests);

        String message = messageSource.getMessage(
                "success.requestsRetrieved",
                null,
                locale
        );

        return SaayamResponse.success(
                SaayamStatusCode.REQUESTS_RETRIEVED,
                message,
                pagedResponse
        );
    }

    @Override
    @Transactional(readOnly = true)
    public SaayamResponse<PagedResponse<GetHelpRequestsDTO>> getUserHelpRequests(String userId, int page, int size, Locale locale) {
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Direction.DESC, "lastUpdatedAt")
        );

        Page<GetHelpRequestsDTO> requests =
                requestRepository.findHelpRequestsByUserId(
                        userId,
                        RequestStatusEnum.DELETED.getId(),
                        pageable
                );

        PagedResponse<GetHelpRequestsDTO> pagedResponse =
                new PagedResponse<>(requests);

        String message = messageSource.getMessage(
                "success.requestsRetrieved",
                null,
                locale
        );

        return SaayamResponse.success(
                SaayamStatusCode.REQUESTS_RETRIEVED,
                message,
                pagedResponse
        );
    }

    @Override
    @Transactional(readOnly = true)
    public SaayamResponse<PagedResponse<AdminRequestDTO>> getAdminRequests(
            Pageable pageable,
            Locale locale
    ) {

        Page<AdminRequestDTO> requests =
                requestRepository.findAdminRequests(
                        RequestStatusEnum.DELETED.getId(),
                        pageable
                );

        PagedResponse<AdminRequestDTO> pagedResponse =
                new PagedResponse<>(requests);

        String message = messageSource.getMessage(
                "success.requestsRetrieved",
                null,
                locale
        );

        return SaayamResponse.success(
                SaayamStatusCode.REQUESTS_RETRIEVED,
                message,
                pagedResponse
        );
    }

   @Override
   @Transactional
   public SaayamResponse<Request> updateRequest(RequestUpdateDTO requestUpdateDTO, Locale locale) {

        String creatorId = requestUpdateDTO.getCreatorId();
        String requestId = requestUpdateDTO.getRequestId();

        Request request = findActiveRequest(
                creatorId,
                requestId,
                locale
        );

        if (request.getRequestStatus().getRequestStatusId()
                == RequestStatusEnum.CANCELLED.getId()) {

            throw new InvalidRequestException(
                    messageSource.getMessage(
                            "error.updateCancelledRequest",
                            new Object[]{requestId},
                            locale
                    )
            );
        }

        updateRequestFields(
                request,
                requestUpdateDTO,
                locale
        );

        updateGuestDetails(
                requestId,
                requestUpdateDTO.getGuestDetails()
        );

        replaceAdditionalInfo(
                requestId,
                requestUpdateDTO.getAdditionalFields(),
                creatorId
        );

        request.setLastUpdatedAt(ZonedDateTime.now());

        Request updatedRequest =
                requestRepository.save(request);

        logger.info(
                "Updated request with ID: {}",
                requestId
        );

        String message = messageSource.getMessage(
                "success.requestUpdated",
                new Object[]{requestId},
                locale
        );

        return SaayamResponse.success(
                SaayamStatusCode.REQUEST_UPDATED,
                message,
                updatedRequest
        );
}

    @Override
    @Transactional
    public SaayamResponse<Void> deleteRequest(String creatorId, String requestId, String deletionReason, Locale locale) {
        if (creatorId == null || creatorId.isBlank()) {
            throw new InvalidRequestException(
                    messageSource.getMessage("error.missingCreatorId", null, locale));
        }
        if (requestId == null || requestId.isBlank()) {
            throw new InvalidRequestException(
                    messageSource.getMessage("error.missingRequestId", null, locale));
        }
        if (deletionReason == null || deletionReason.isBlank()) {
            throw new InvalidRequestException(
                    messageSource.getMessage("error.missingDeletionReason", null, locale));
        }

        // Ownership check: the lookup is scoped to the requester, so a request that
        // belongs to somebody else is reported as not found rather than deleted.
        Request request = findRequestIncludingDeleted(creatorId, requestId, locale);

        if (request.getRequestStatus().getRequestStatusId() == RequestStatusEnum.DELETED.getId()) {
            throw new ConflictException(
                    messageSource.getMessage("error.requestAlreadyDeleted", new Object[]{requestId}, locale));
        }

        RequestStatus deletedStatus = getRequestStatus(RequestStatusEnum.DELETED.getId(), locale);
        request.setRequestStatus(deletedStatus);
        request.setDeletionReason(deletionReason);
        request.setLastUpdatedAt(ZonedDateTime.now());
        requestRepository.save(request);

        logger.info("Soft-deleted request {} for requester {} (reason: {})", requestId, creatorId, deletionReason);
        String message = messageSource.getMessage("success.requestDeleted", new Object[]{requestId}, locale);
        return SaayamResponse.success(SaayamStatusCode.REQUEST_DELETED, message, null);
    }
    
    
    /*@Override
    @Transactional
    public SaayamResponse<Void> deleteRequest(String creatorId, String requestId, Locale locale) {
        Request request = findRequestIncludingDeleted(creatorId, requestId, locale);

        if (request.getRequestStatus().getRequestStatusId() != RequestStatusEnum.DELETED.getId()) {
            RequestStatus deletedStatus = getRequestStatus(RequestStatusEnum.DELETED.getId(), locale);
            request.setRequestStatus(deletedStatus);
            request.setLastUpdatedAt(ZonedDateTime.now());
            requestRepository.save(request);

            logger.info("Deleted request with ID: {}", requestId);
            String message = messageSource.getMessage("success.requestDeleted", new Object[]{requestId}, locale);
            return SaayamResponse.success(SaayamStatusCode.REQUEST_DELETED, message, null);
        } else {
            throw new ConflictException(
                    messageSource.getMessage("error.requestAlreadyDeleted", new Object[]{requestId}, locale));
        }
    }*/

    @Override
    @Transactional
    public SaayamResponse<Request> cancelRequest(String creatorId, String requestId, Locale locale) {
        Request request = findActiveRequest(creatorId, requestId, locale);

        if (request.getRequestStatus().getRequestStatusId() == RequestStatusEnum.CANCELLED.getId()) {
            throw new InvalidRequestException(
                    messageSource.getMessage("error.requestAlreadyCancelled", new Object[]{requestId}, locale)
            );
        }

        RequestStatus cancelledStatus = getRequestStatus(RequestStatusEnum.CANCELLED.getId(), locale);
        request.setRequestStatus(cancelledStatus);
        request.setLastUpdatedAt(ZonedDateTime.now());
        Request cancelledRequest = requestRepository.save(request);

        logger.info("Cancelled request with ID: {}", requestId);
        String message = messageSource.getMessage("success.requestCancelled", new Object[]{requestId}, locale);
        return SaayamResponse.success(SaayamStatusCode.REQUEST_CANCELLED, message, cancelledRequest);
    }

    @Override
    @Transactional
    public SaayamResponse<Request> resumeRequest(String creatorId, String requestId, Locale locale) {
        Request request = findActiveRequest(creatorId, requestId, locale);

        if (request.getRequestStatus().getRequestStatusId() != RequestStatusEnum.CANCELLED.getId()) {
            throw new InvalidRequestException(
                    messageSource.getMessage("error.requestNotCancelled", new Object[]{requestId}, locale)
            );
        }

        RequestStatus createdStatus = getRequestStatus(RequestStatusEnum.CREATED.getId(), locale);
        request.setRequestStatus(createdStatus);
        request.setLastUpdatedAt(ZonedDateTime.now());
        Request resumedRequest = requestRepository.save(request);

        logger.info("Resumed request with ID: {}", requestId);
        String message = messageSource.getMessage("success.requestResumed", new Object[]{requestId}, locale);
        return SaayamResponse.success(SaayamStatusCode.REQUEST_RESUMED, message, resumedRequest);
    }

    private void validateEnumIds(RequestDTO requestDTO, Locale locale) {
        validateEnumId(requestDTO.getRequestPriority().getRequestPriorityId(), "RequestPriority", locale);
        validateEnumId(requestDTO.getRequestType().getRequestTypeId(), "RequestType", locale);
        validateEnumId(requestDTO.getHelpCategory().getCatId(), "HelpCategory", locale); // ✅
        validateEnumId(requestDTO.getRequestFor().getRequestForId(), "RequestFor", locale);
    }

    private RequestIsLeadVolunteer getIsLeadVolunteer(Integer id, Locale locale) {
        return requestIsLeadVolunteerRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(
                        messageSource.getMessage("error.invalidIsLeadVolunteer", new Object[]{id}, locale)
                ));
    }


    private void validateEnumId(Object id, String enumType, Locale locale) {
        if (id == null) {
            throw new EnumUnspecifiedException(
                    messageSource.getMessage("error.enumUnspecified", new Object[]{enumType}, locale)
            );
        }
    }

    private RequestPriority getRequestPriority(Integer id, Locale locale) {
        return requestPriorityRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(
                        messageSource.getMessage("error.invalidRequestPriority", new Object[]{id}, locale)
                ));
    }

    private RequestType getRequestType(Integer id, Locale locale) {
        return requestTypeRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(
                        messageSource.getMessage("error.invalidRequestType", new Object[]{id}, locale)
                ));
    }

    private HelpCategory getHelpCategory(String id, Locale locale) {
        return helpCategoryRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(
                        messageSource.getMessage("error.invalidHelpCategory", new Object[]{id}, locale)
                ));
    }

    private RequestFor getRequestFor(Integer id, Locale locale) {
        return requestForRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(
                        messageSource.getMessage("error.invalidRequestFor", new Object[]{id}, locale)
                ));
    }

    private RequestStatus getRequestStatus(Integer id, Locale locale) {
        return requestStatusRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(
                        messageSource.getMessage("error.invalidRequestStatus", new Object[]{id}, locale)
                ));
    }

    private Request findActiveRequest(String creatorId, String requestId, Locale locale) {
        return requestRepository.findActiveByRequestIdAndCreatorId(requestId, creatorId, RequestStatusEnum.DELETED.getId())
                .orElseThrow(() -> new NotFoundException(
                        messageSource.getMessage("error.requestNotFound", new Object[]{requestId, creatorId}, locale)
                ));
    }

    private Request findRequestIncludingDeleted(String creatorId, String requestId, Locale locale) {
        return requestRepository.findByRequestIdAndCreatorIdIncludingDeleted(requestId, creatorId)
                .orElseThrow(() -> new NotFoundException(
                        messageSource.getMessage("error.requestNotFound", new Object[]{requestId, creatorId}, locale)
                ));
    }

    /**
     * Runs a new request through sentiment analysis and, if it is flagged, stores it in
     * fraud_requests instead of requests.
     *
     * Returns an empty Optional for a good request, which tells createRequest to carry
     * on with the normal flow. Returns a populated response for a flagged request,
     * which createRequest returns straight to the caller - so nothing is written to
     * `requests`, no attachments are uploaded, and volunteer matching never starts.
     *
     * Workflow reference: Create Help Request - Based on Sentiment Analysis (wiki).
     * Scores 1, 2 and 3 all go to the one bad-request table; ref_code records which.
     * The attempt-based escalation for score 1 and the emergency alerting for scores
     * 2 and 3 are later work and are deliberately not done here.
     */
    private Optional<SaayamResponse<Request>> sentimentAnalysisIntegration(
            String creatorId,
            String beneficiaryId,
            RequestDTO requestDTO,
            RequestPriority requestPriority,
            RequestType requestType,
            HelpCategory helpCategory,
            RequestFor requestFor,
            RequestStatus requestStatus,
            RequestIsLeadVolunteer isLeadVolunteer,
            Locale locale) {

        SentimentResultDTO sentiment = sentimentService.analyse(
                requestDTO.getRequestSubject(),
                requestDTO.getRequestDescription());

        if (sentiment.isGoodRequest()) {
            logger.info("Sentiment analysis passed for creator {} - continuing normally",
                    creatorId);
            return Optional.empty();
        }

        ZonedDateTime now = ZonedDateTime.now();

        // Deliberately CREATED, not the MATCHING_VOLUNTEER status the caller resolved:
        // a flagged request is never routed to a volunteer, so saying it is matching
        // one would be untrue.
        RequestStatus flaggedStatus =
                getRequestStatus(RequestStatusEnum.CREATED.getId(), locale);

        FraudRequest fraudRequest = FraudRequest.builder()
                .requestUserId(creatorId)
                .beneficiaryId(beneficiaryId)
                .requestStatus(flaggedStatus)
                .requestPriority(requestPriority)
                .requestType(requestType)
                .helpCategory(helpCategory)
                .requestFor(requestFor)
                .isLeadVolunteer(isLeadVolunteer)
                .requestLocation(createPoint(requestDTO.getLatitude(), requestDTO.getLongitude()))
                .requestSubject(requestDTO.getRequestSubject())
                .requestDescription(requestDTO.getRequestDescription())
                .audioRequestDescription(requestDTO.getAudioRequestDescription())
                .isCalamity(requestDTO.getIsCalamity())
                .requestDocumentLink(requestDTO.getRequestDocumentLink())
                .refCode(sentiment.getCode())
                .submittedAt(now)
                .servicedAt(requestDTO.getServicedAt())
                .lastUpdatedAt(now)
                .isEmergencyAlerted(false)
                .build();

        FraudRequest saved = fraudRequestRepository.save(fraudRequest);

        logger.warn("Request from creator {} flagged with sentiment code {} and stored "
                        + "as {} - volunteer matching skipped",
                creatorId, sentiment.getCode(), saved.getRequestId());

        String message = messageSource.getMessage(
                "success.requestFlagged",
                new Object[]{saved.getRequestId(), sentiment.getCode()},
                locale);

        return Optional.of(
                SaayamResponse.success(SaayamStatusCode.REQUEST_CREATED, message, null));
    }

    private Request buildRequest(
            String creatorId,
            String beneficiaryId,
            RequestDTO requestDTO,
            RequestPriority requestPriority,
            RequestType requestType,
            HelpCategory helpCategory,
            RequestFor requestFor,
            RequestStatus requestStatus,
            RequestIsLeadVolunteer isLeadVolunteer
    ) {
        ZonedDateTime now = ZonedDateTime.now();
        return Request.builder()
                .creatorId(creatorId)
                .beneficiaryId(beneficiaryId)
                .requestStatus(requestStatus)
                .requestPriority(requestPriority)
                .requestType(requestType)
                .helpCategory(helpCategory)
                .requestFor(requestFor)
                .isLeadVolunteer(isLeadVolunteer)
                .leadVolunteerId(
                        requestDTO.getIsLeadVolunteer() != null
                        && requestDTO.getIsLeadVolunteer() == 1
                        ? creatorId
                        : null
                )

                .requestLocation(
                        createPoint(
                                requestDTO.getLatitude(),
                                requestDTO.getLongitude()
                        )
                )
                .requestSubject(requestDTO.getRequestSubject())
                .requestDescription(requestDTO.getRequestDescription())
                .audioRequestDescription(requestDTO.getAudioRequestDescription())
                .isCalamity(requestDTO.getIsCalamity())
                .requestDocumentLink(requestDTO.getRequestDocumentLink())
                .submittedAt(now)
                .servicedAt(requestDTO.getServicedAt())
                .lastUpdatedAt(now)

                .build();
    }

    private void updateRequestFields(Request request, RequestUpdateDTO requestUpdateDTO, Locale locale) {
        Optional.ofNullable(requestUpdateDTO.getRequestStatus())
            .ifPresent(status ->
                    request.setRequestStatus(
                            getRequestStatus(
                                    status.getRequestStatusId(),
                                    locale
                            )
                    )
            );

        Optional.ofNullable(requestUpdateDTO.getRequestPriority())
                .ifPresent(priority ->
                        request.setRequestPriority(
                                getRequestPriority(
                                        priority.getRequestPriorityId(),
                                        locale
                                )
                        )
                );

        Optional.ofNullable(requestUpdateDTO.getRequestType())
                .ifPresent(type ->
                        request.setRequestType(
                                getRequestType(
                                        type.getRequestTypeId(),
                                        locale
                                )
                        )
                );

        Optional.ofNullable(requestUpdateDTO.getHelpCategory())
                .ifPresent(cat ->
                        request.setHelpCategory(
                                getHelpCategory(
                                        cat.getCatId(),
                                        locale
                                )
                        )
                );

        Optional.ofNullable(requestUpdateDTO.getRequestFor())
                .ifPresent(requestFor ->
                        request.setRequestFor(
                                getRequestFor(
                                        requestFor.getRequestForId(),
                                        locale
                                )
                        )
                );

        if (requestUpdateDTO.getLatitude() != null
        || requestUpdateDTO.getLongitude() != null) {

    request.setRequestLocation(
            createPoint(
                    requestUpdateDTO.getLatitude(),
                    requestUpdateDTO.getLongitude()
            )
    );
}

        Optional.ofNullable(requestUpdateDTO.getRequestSubject())
                .ifPresent(request::setRequestSubject);

        Optional.ofNullable(requestUpdateDTO.getRequestDescription())
                .ifPresent(request::setRequestDescription);

        Optional.ofNullable(requestUpdateDTO.getAudioRequestDescription())
                .ifPresent(request::setAudioRequestDescription);

        Optional.ofNullable(requestUpdateDTO.getIsCalamity())
                .ifPresent(request::setIsCalamity);

        Optional.ofNullable(requestUpdateDTO.getRequestDocumentLink())
                .ifPresent(request::setRequestDocumentLink);

        Optional.ofNullable(requestUpdateDTO.getIsLeadVolunteer())
        .ifPresent(volId -> {

            request.setIsLeadVolunteer(
                    getIsLeadVolunteer(volId, locale)
            );

            if (volId == 1) {
                request.setLeadVolunteerId(
                        requestUpdateDTO.getCreatorId()
                );
            } else {
                request.setLeadVolunteerId(null);
            }
        });

        Optional.ofNullable(requestUpdateDTO.getServicedAt())
                .ifPresent(request::setServicedAt);
    }

    private void updateGuestDetails(String requestId, GuestDetailsDTO guestDetailsDTO) {

        if (guestDetailsDTO == null) {
            return;
        }

        RequestGuestDetails guestDetails =
                requestGuestDetailsRepository
                        .findById(requestId)
                        .orElse(
                                RequestGuestDetails.builder()
                                        .requestId(requestId)
                                        .build()
                        );

        guestDetails.setReqFname(
                guestDetailsDTO.getReqFname()
        );

        guestDetails.setReqLname(
                guestDetailsDTO.getReqLname()
        );

        guestDetails.setReqEmail(
                guestDetailsDTO.getReqEmail()
        );

        guestDetails.setReqPhone(
                guestDetailsDTO.getReqPhone()
        );

        guestDetails.setReqAge(
                guestDetailsDTO.getReqAge()
        );

        guestDetails.setReqGender(
                guestDetailsDTO.getReqGender()
        );

        guestDetails.setReqPrefLang(
                guestDetailsDTO.getReqPrefLang()
        );

        requestGuestDetailsRepository.save(guestDetails);
}

    private void replaceAdditionalInfo(String requestId, Map<String, Object> additionalFields, String creatorId) {

        if (additionalFields == null) {
            return;
        }

        reqAddInfoRepository.deleteByReqId(requestId);

        if (additionalFields.isEmpty()) {
            return;
        }

        String userTimezone =
                getUserTimezone(creatorId);

        insertAdditionalInfo(
                requestId,
                additionalFields,
                userTimezone
        );
}

    @Override
    @Transactional(readOnly = true)
    public SaayamResponse<Map<String, Object>> getAdditionalFieldsByRequestId(
            String requestId, Locale locale) {
        if (!requestRepository.existsById(requestId)) {
            throw new NotFoundException(
                    messageSource.getMessage("error.requestNotFound", new Object[]{requestId, ""}, locale)
            );
        }

        List<ReqAddInfo> rows = reqAddInfoRepository.findByReqId(requestId);
        Map<String, Object> additionalFields = buildAdditionalFieldsMap(rows);

        logger.info("Retrieved {} additional field groups for requestId: {}", additionalFields.size(), requestId);
        String message = messageSource.getMessage("success.requestFound", new Object[]{requestId}, locale);
        return SaayamResponse.success(SaayamStatusCode.SUCCESS, message, additionalFields);
    }

    /**
     * Orders dotted metadata ids (1.3.1.A, 1.3.1.A.10) segment by segment, comparing
     * numeric segments as numbers so 1.1.B.2 sorts before 1.1.B.10 rather than after it.
     */
    private static final Comparator<String> ID_ORDER = (a, b) -> {
        String[] left = a.split("\\.");
        String[] right = b.split("\\.");
        for (int i = 0; i < Math.min(left.length, right.length); i++) {
            String x = left[i];
            String y = right[i];
            int cmp = (isNumericSegment(x) && isNumericSegment(y))
                    ? Integer.compare(Integer.parseInt(x), Integer.parseInt(y))
                    : x.compareTo(y);
            if (cmp != 0) {
                return cmp;
            }
        }
        return Integer.compare(left.length, right.length);
    };

    private static boolean isNumericSegment(String segment) {
        if (segment.isEmpty() || segment.length() > 9) {
            return false;
        }
        for (int i = 0; i < segment.length(); i++) {
            if (!Character.isDigit(segment.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private Map<String, Object> buildAdditionalFieldsMap(List<ReqAddInfo> rows) {
        // TreeMap so field keys come back sorted (e.g. 1.1.A, 1.1.B, 1.1.C)
        Map<String, List<ReqAddInfo>> byFieldId = rows.stream()
                .collect(Collectors.groupingBy(ReqAddInfo::getFieldId,
                        () -> new TreeMap<>(ID_ORDER), Collectors.toList()));

        Map<String, Object> result = new LinkedHashMap<>();

        for (Map.Entry<String, List<ReqAddInfo>> entry : byFieldId.entrySet()) {
            String fieldId = entry.getKey();
            List<ReqAddInfo> fieldRows = entry.getValue();

            boolean anyItemId = fieldRows.stream().anyMatch(r -> r.getItemId() != null);
            boolean anyFieldValue = fieldRows.stream().anyMatch(r -> r.getFieldValue() != null);

            if (!anyItemId) {
                // simple value field (string, number, standalone date/datetime)
                String value = fieldRows.get(0).getFieldValue();
                Map<String, String> dateTimeParts = splitDateTime(fieldId, value);
                result.put(fieldId, dateTimeParts != null ? dateTimeParts : value);
            } else if (!anyFieldValue) {
                // list-type field
                List<String> items = fieldRows.stream()
                        .map(ReqAddInfo::getItemId)
                        .filter(Objects::nonNull)
                        .sorted(ID_ORDER)
                        .collect(Collectors.toList());
                result.put(fieldId, items);
            } else {
                // nested map (date sub-items, currency amounts, etc.), keys sorted the
                // same way as the list items above
                Map<String, Object> nested = new TreeMap<>(ID_ORDER);
                for (ReqAddInfo row : fieldRows) {
                    if (row.getItemId() != null) {
                        String itemId = row.getItemId();
                        String itemValue = row.getFieldValue();
                        Map<String, String> dateTimeParts = splitDateTime(itemId, itemValue);
                        if (dateTimeParts != null) {
                            // flatten "<itemId>_date"/"<itemId>_time" into the parent map
                            nested.putAll(dateTimeParts);
                        } else {
                            nested.put(itemId, itemValue);
                        }
                    }
                }
                result.put(fieldId, nested);
            }
        }

        return result;
    }

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    /**
     * If {@code value} is an ISO date-time (e.g. "2026-06-13T04:00:00Z"), split it
     * into "&lt;fieldId&gt;_date" (yyyy-MM-dd) and "&lt;fieldId&gt;_time" (HH:mm, 24-hour)
     * so the frontend receives the date and time separately. Returns {@code null}
     * for plain strings/numbers/dates that are not a full date-time, leaving the
     * original value untouched. The stored offset is preserved (no timezone shift).
     */
    private Map<String, String> splitDateTime(String fieldId, String value) {
        if (value == null || !value.contains("T")) {
            return null;
        }
        java.time.LocalDate date;
        java.time.LocalTime time;
        try {
            OffsetDateTime odt = OffsetDateTime.parse(value); // handles trailing Z or +hh:mm
            date = odt.toLocalDate();
            time = odt.toLocalTime();
        } catch (DateTimeParseException withOffset) {
            try {
                LocalDateTime ldt = LocalDateTime.parse(value); // no offset present
                date = ldt.toLocalDate();
                time = ldt.toLocalTime();
            } catch (DateTimeParseException noOffset) {
                return null; // not a date-time; keep original value
            }
        }
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put(fieldId + "_date", date.toString());
        parts.put(fieldId + "_time", time.format(TIME_FORMAT));
        return parts;
    }

    private void insertAdditionalInfo(String reqId, Map<String, Object> additionalFields,
                                      String userTimezone) {
        for (Map.Entry<String, Object> entry : additionalFields.entrySet()) {
            String fieldId = entry.getKey();
            Object value = entry.getValue();

            if (value instanceof List) {
                // list-type field — one row per selected item
                List<String> items = (List<String>) value;
                for (String itemId : items) {
                    if (itemId == null || itemId.isBlank()) continue;
                    reqAddInfoRepository.save(ReqAddInfo.builder()
                            .reqId(reqId)
                            .fieldId(fieldId)
                            .itemId(itemId)
                            .fieldValue(null)
                            .build());
                }

            } else if (value instanceof Map) {
                Map<String, String> nestedMap = (Map<String, String>) value;

                // check if it's a date/time field or currency/other nested field
                boolean isDateField = nestedMap.keySet().stream()
                        .anyMatch(k -> k.endsWith("_date") || k.endsWith("_time"));

                if (isDateField) {
                    handleDateRangeField(reqId, fieldId, nestedMap, userTimezone);
                } else {
                    handleNestedValueField(reqId, fieldId, nestedMap);
                }

            } else {
                // string/int/float/currency — one row, itemId is NULL
                String fieldValue = value != null ? value.toString().trim() : null;
                reqAddInfoRepository.save(ReqAddInfo.builder()
                        .reqId(reqId)
                        .fieldId(fieldId)
                        .itemId(null)
                        .fieldValue(fieldValue)
                        .build());
            }
        }
        logger.info("Inserted {} additional fields for reqId: {}",
                additionalFields.size(), reqId);
    }


    private <T> T withRetry(String stepName, int maxAttempts,
                            java.util.concurrent.Callable<T> action) throws Exception {
        int attempts = 0;
        Exception lastException = null;

        while (attempts < maxAttempts) {
            try {
                attempts++;
                logger.info("Step '{}' - attempt {}/{}", stepName, attempts, maxAttempts);
                return action.call();
            } catch (DataIntegrityViolationException e) {
                // don't retry — fail immediately with clean error
                logger.error("Step '{}' — data integrity error, not retrying: {}",
                        stepName, e.getMessage());
                throw new InvalidRequestException(
                        "Invalid field value — one or more item IDs do not exist in the system"
                );
            } catch (Exception e) {
                lastException = e;
                logger.warn("Step '{}' failed on attempt {}/{}: {}",
                        stepName, attempts, maxAttempts, e.getMessage());
                if (attempts < maxAttempts) {
                    Thread.sleep(100L * attempts);
                }
            }
        }

        logger.error("Step '{}' failed after {} attempts", stepName, maxAttempts);
        throw lastException;
    }

    private String getUserTimezone(String requesterId) {
        return userRepository.findTimeZoneByUserId(requesterId)
                .orElseGet(() -> {
                    logger.warn("No timezone found for user: {} — defaulting to UTC",
                            requesterId);
                    return "UTC";
                });
    }

    private void handleDateRangeField(String reqId, String fieldId,
                                      Map<String, String> dateMap,
                                      String userTimezone) {
        ZoneId userZone;
        try {
            userZone = ZoneId.of(userTimezone);
        } catch (Exception e) {
            logger.warn("Invalid timezone '{}' — defaulting to UTC", userTimezone);
            userZone = ZoneOffset.UTC;
        }

        // group date and time by slot
        Map<String, String> dateBySlot = new java.util.HashMap<>();
        Map<String, String> timeBySlot = new java.util.HashMap<>();

        for (Map.Entry<String, String> e : dateMap.entrySet()) {
            String key = e.getKey();   // e.g. "6.1.B.1_date" or "6.1.B.1_time"
            String val = e.getValue();

            if (key.endsWith("_date")) {
                String slot = key.replace("_date", ""); // "6.1.B.1"
                dateBySlot.put(slot, val);
            } else if (key.endsWith("_time")) {
                String slot = key.replace("_time", ""); // "6.1.B.1"
                timeBySlot.put(slot, val);
            }
        }

        // combine date + time per slot and convert to UTC
        for (String slot : dateBySlot.keySet()) {
            String date = dateBySlot.get(slot);  // "2026-04-10"
            String time = timeBySlot.getOrDefault(slot, "00:00"); // "10:00"
            String combined = date + "T" + time + ":00"; // "2026-04-10T10:00:00"

            try {
                ZoneId finalUserZone = userZone;
                String utcValue = LocalDateTime.parse(combined)
                        .atZone(finalUserZone)
                        .withZoneSameInstant(ZoneOffset.UTC)
                        .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);

                logger.info("Date field — slot: {}, combined: {}, timezone: {}, UTC: {}",
                        slot, combined, userTimezone, utcValue);

                // standalone field: slot == fieldId → item_id = null
                // list sub-item: slot != fieldId → item_id = slot
                boolean isStandalone = slot.equals(fieldId);

                reqAddInfoRepository.save(ReqAddInfo.builder()
                        .reqId(reqId)
                        .fieldId(fieldId)
                        .itemId(isStandalone ? null : slot)
                        .fieldValue(utcValue)
                        .build());

            } catch (Exception ex) {
                logger.error("Failed to parse date for slot {}: {}", slot, combined);
                throw new InvalidRequestException(
                        "Invalid date format for field " + fieldId +
                                " slot " + slot + ". Expected date: 'YYYY-MM-DD' and time: 'HH:mm'"
                );
            }
        }
    }

    private void handleNestedValueField(String reqId, String fieldId,
                                        Map<String, String> nestedMap) {
        for (Map.Entry<String, String> e : nestedMap.entrySet()) {
            String itemId = e.getKey();       // e.g. "4.3.3.C.1"
            String fieldValue = e.getValue(); // e.g. "100"

            if (fieldValue == null || fieldValue.isBlank()) continue;

            logger.info("Nested value field — fieldId: {}, itemId: {}, value: {}",
                    fieldId, itemId, fieldValue);

            reqAddInfoRepository.save(ReqAddInfo.builder()
                    .reqId(reqId)
                    .fieldId(fieldId)
                    .itemId(itemId)
                    .fieldValue(fieldValue)
                    .build());
        }
    }

    private Point createPoint(Double latitude, Double longitude) {

    if (latitude == null && longitude == null) {
        return null;
    }

    if (latitude == null || longitude == null) {
        throw new InvalidRequestException(
                "Both latitude and longitude are required"
        );
    }

    if (latitude < -90 || latitude > 90) {
        throw new InvalidRequestException(
                "Latitude must be between -90 and 90"
        );
    }

    if (longitude < -180 || longitude > 180) {
        throw new InvalidRequestException(
                "Longitude must be between -180 and 180"
        );
    }

    GeometryFactory geometryFactory =
            new GeometryFactory(
                    new PrecisionModel(),
                    4326
            );

    Point point = geometryFactory.createPoint(
            new Coordinate(longitude, latitude)
    );

    point.setSRID(4326);

    return point;
}

    @Override
@Transactional
public SaayamResponse<String> processVolunteerAction(
        VolunteerRequestActionDTO actionDTO,
        Locale locale) {

    if (actionDTO == null
            || actionDTO.getRequestId() == null
            || actionDTO.getRequestId().isBlank()
            || actionDTO.getVolunteerId() == null
            || actionDTO.getVolunteerId().isBlank()
            || actionDTO.getAction() == null
            || actionDTO.getAction().isBlank()) {

        throw new InvalidRequestException(
                "requestId, volunteerId and action are required"
        );
    }

    String requestId = actionDTO.getRequestId().trim();
    String volunteerId = actionDTO.getVolunteerId().trim();
    String action = actionDTO.getAction().trim().toUpperCase();

    // ----------------------------
    // DECLINE
    // ----------------------------
    if ("DECLINE".equals(action)) {

        logger.info(
                "Volunteer {} declined request {}",
                volunteerId,
                requestId
        );

        return SaayamResponse.success(
                SaayamStatusCode.REQUEST_VOLUNTEER_DECLINED,
                "Volunteer declined request",
                "DECLINED"
        );
    }

    if (!"ACCEPT".equals(action)) {
        throw new InvalidRequestException(
                "Action must be ACCEPT or DECLINE"
        );
    }

    // ----------------------------
    // ACCEPT - atomic claim
    // ----------------------------
    int updated =
            requestRepository.assignLeadVolunteerIfUnassigned(
                    requestId,
                    volunteerId,
                    RequestStatusEnum.MATCHING_VOLUNTEER.getId(),
                    RequestStatusEnum.IN_PROGRESS.getId()
            );

    // Someone else already accepted
    if (updated == 0) {

        boolean alreadyLead = requestRepository.findById(requestId)
                .map(r -> volunteerId.equals(r.getLeadVolunteerId()))
                .orElse(false);

        if (alreadyLead) {
            return SaayamResponse.success(
                    SaayamStatusCode.REQUEST_VOLUNTEER_ACCEPTED,
                    "Volunteer is already the lead for this request",
                    "ACCEPTED"
            );
        }

        logger.info(
                "Volunteer {} could not accept request {} because it is already assigned",
                volunteerId,
                requestId
        );

        throw new ConflictException(
                "Request is already assigned to another volunteer"
        );
    }

    LocalDateTime now =
            LocalDateTime.now(ZoneOffset.UTC);

    VolunteerAssigned assignment =
            VolunteerAssigned.builder()
                    .requestId(requestId)
                    .volunteerId(volunteerId)
                    .volunteerType("LEAD")
                    .lastUpdateDate(now)
                    .lastUpdatedAt(now)
                    .build();

    volunteerAssignedRepository.save(assignment);

    logger.info(
            "Volunteer {} accepted request {} and became lead volunteer",
            volunteerId,
            requestId
    );

    return SaayamResponse.success(
            SaayamStatusCode.REQUEST_VOLUNTEER_ACCEPTED,
            "Volunteer assigned successfully",
            "ACCEPTED"
    );
}


    //    surajAlluri_filesAttachment_53
    @Transactional
    public List<String> uploadMultipleAttachments(
            String requesterId,
            String requestId,
            List<MultipartFile> files,
            Locale locale
    ) {
        if (files == null || files.isEmpty()) {
            throw new InvalidRequestException("No files provided");
        }
        Request request = findActiveRequest(requesterId, requestId, locale);
        List<String> existing = parseAttachmentPaths(request.getRequestDocumentLink());
        List<String> validExisting = existing.stream()
                .filter(path -> doesFileExist(getKey(path)))
                .toList();
        if (validExisting.size() + files.size() > 5) {
            throw new InvalidRequestException("Maximum 5 attachments allowed");
        }
        List<String> newPaths = new ArrayList<>();
        List<String> responseUrls = new ArrayList<>();
        for (MultipartFile file : files) {
            validateFile(file);
            String original = file.getOriginalFilename();
            if (original == null || original.isBlank()) {
                throw new InvalidRequestException("Invalid file name");
            }
            String cleanFileName = original
                    .replaceAll("\\s+", "_")
                    .replaceAll("[^a-zA-Z0-9._-]", "");
            String fileName = requestId + "_" + System.currentTimeMillis() + "_" + cleanFileName;
            String key = "requests/" + requestId + "/helpRequestFiles/" + fileName;
            try {
                s3Client.putObject(
                        PutObjectRequest.builder()
                                .bucket(bucket)
                                .key(key)
                                .contentType(file.getContentType())
                                .build(),
                        RequestBody.fromBytes(file.getBytes())
                );
            } catch (Exception e) {
                throw new RuntimeException("Failed to upload file", e);
            }
            String s3Path = "s3://" + bucket + "/" + key;
            newPaths.add(s3Path);
            responseUrls.add(buildFileUrlFromS3Path(s3Path));
        }
        existing.addAll(newPaths);
        request.setRequestDocumentLink(toJson(existing));
        requestRepository.save(request);
        return responseUrls;
    }
    @Transactional
    public List<Map<String, String>> getAttachments(
            String requesterId,
            String requestId,
            Locale locale
    ) {
        Request request = findActiveRequest(requesterId, requestId, locale);
        //log.info("ATTACHMENT JSON FROM DB: {}", request.getRequestDocumentLink());
        List<String> paths = parseAttachmentPaths(request.getRequestDocumentLink());
        List<String> validPaths = new ArrayList<>();
        List<Map<String, String>> response = new ArrayList<>();
        for (String path : paths) {
            String key = getKey(path);
            if (!doesFileExist(key)) {
                continue;
            }
            validPaths.add(path);
            String fileName = key.substring(key.lastIndexOf("/") + 1);
            response.add(Map.of(
                    "fileName", fileName,
                    "url", buildFileUrlFromS3Path(path)
            ));
        }
        if (validPaths.size() != paths.size()) {
            request.setRequestDocumentLink(toJson(validPaths));
            requestRepository.save(request);
        }
        return response;
    }
    @Transactional
    public void deleteAttachment(
            String requesterId,
            String requestId,
            String fileName,
            Locale locale
    ) {
        Request request = findActiveRequest(requesterId, requestId, locale);
        List<String> existingPaths = parseAttachmentPaths(request.getRequestDocumentLink());
        if (existingPaths.isEmpty()) {
            throw new NotFoundException("No attachments found");
        }
        String matchedPath = existingPaths.stream()
                .filter(p -> {
                    String key = getKey(p);
                    return key.substring(key.lastIndexOf("/") + 1).equals(fileName);
                })
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Attachment not found"));
        String key = getKey(matchedPath);
        if (doesFileExist(key)) {
            try {
                s3Client.deleteObject(
                        DeleteObjectRequest.builder()
                                .bucket(bucket)
                                .key(key)
                                .build()
                );
            } catch (Exception e) {
                throw new RuntimeException("Failed to delete file from S3", e);
            }
        }
        existingPaths.remove(matchedPath);
        request.setRequestDocumentLink(toJson(existingPaths));
        requestRepository.save(request);
    }
    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidRequestException("File is empty");
        }
        if (file.getSize() > maxBytes) {
            throw new InvalidRequestException("File size exceeds limit");
        }
        String contentType = file.getContentType();
        List<String> allowed = Arrays.stream(allowedMimeCsv.split(","))
                .map(String::trim)
                .toList();
        if (contentType == null || !allowed.contains(contentType)) {
            throw new InvalidRequestException("Invalid file type");
        }
    }
    private List<String> parseAttachmentPaths(String json) {
        try {
            if (json == null || json.isBlank()) {
                return new ArrayList<>();
            }
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }
    private String toJson(List<String> paths) {
        try {
            return objectMapper.writeValueAsString(paths);
        } catch (Exception e) {
            throw new RuntimeException("JSON conversion failed", e);
        }
    }
    private String buildFileUrlFromS3Path(String s3Path) {
        String key = getKey(s3Path);
        return "https://" + bucket + ".s3.amazonaws.com/" + key;
    }
    private String getKey(String s3Path) {
        return s3Path.replace("s3://" + bucket + "/", "");
    }
    private boolean doesFileExist(String key) {
        try {
            s3Client.headObject(
                    software.amazon.awssdk.services.s3.model.HeadObjectRequest.builder()
                            .bucket(bucket)
                            .key(key)
                            .build()
            );
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * A file that has passed every validation check, holding the decoded bytes so the
     * upload stage does no further parsing or checking.
     */
    private record ValidatedFile(
            String cleanFileName,
            String contentType,
            byte[] bytes
    ) {}

    /**
     * Validates a whole batch of attachments and returns them decoded. Throws on the
     * first problem, so no caller uploads anything unless every file is acceptable.
     *
     * @param existingValidCount attachments already stored against the request, counted
     *                           towards the five-file cap
     */
    private List<ValidatedFile> validateAttachments(
            List<FileAttachmentDTO> files,
            int existingValidCount) {

        if (files == null || files.isEmpty()) {
            return List.of();
        }

        if (existingValidCount + files.size() > 5) {
            throw new InvalidRequestException("Maximum 5 attachments allowed");
        }

        // Lowercased on both sides: content types arrive from browsers in mixed case,
        // so a case-sensitive match rejected legitimate uploads such as "IMAGE/PNG".
        Set<String> allowed = Arrays.stream(allowedMimeCsv.split(","))
                .map(String::trim)
                .map(String::toLowerCase)
                .collect(Collectors.toSet());

        // Derived from configuration rather than hardcoded, so the message cannot go
        // stale if saayam.s3.maxBytes changes. Whole numbers print as "2 MB", not "2.0 MB".
        double mb = maxBytes / 1048576.0;
        String limit = (mb == Math.rint(mb))
                ? String.format("%.0f MB", mb)
                : String.format("%.1f MB", mb);
        List<ValidatedFile> validated = new ArrayList<>();

        for (FileAttachmentDTO file : files) {

            if (file.getFileName() == null || file.getFileName().isBlank()
                    || file.getBase64() == null || file.getBase64().isBlank()
                    || file.getContentType() == null || file.getContentType().isBlank()) {
                throw new InvalidRequestException("Invalid file payload");
            }

            String contentType = file.getContentType().trim().toLowerCase();

            if (!allowed.contains(contentType)) {
                throw new InvalidRequestException("Invalid file type: " + file.getFileName());
            }

            // Estimate the decoded size from the base64 length and reject early, so an
            // oversized payload is never decoded into memory. The 2-byte allowance
            // covers base64 padding, which would otherwise make a file sitting exactly
            // on the limit look slightly too large.
            if ((long) file.getBase64().length() * 3 / 4 > maxBytes + 2) {
                throw new InvalidRequestException(
                        "File size exceeds " + limit + ": " + file.getFileName());
            }

            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(file.getBase64());
            } catch (IllegalArgumentException e) {
                throw new InvalidRequestException("Invalid base64 format: " + file.getFileName());
            }

            if (bytes.length == 0) {
                throw new InvalidRequestException("File is empty: " + file.getFileName());
            }

            if (bytes.length > maxBytes) {
                throw new InvalidRequestException(
                        "File size exceeds " + limit + ": " + file.getFileName());
            }

            String cleanFileName = file.getFileName()
                    .replaceAll("\\s+", "_")
                    .replaceAll("[^a-zA-Z0-9._-]", "");

            validated.add(new ValidatedFile(cleanFileName, contentType, bytes));
        }

        return validated;
    }

    /**
     * Uploads files that validateAttachments has already cleared, records their paths
     * on the request, and returns their display URLs.
     *
     * If any upload fails partway through, every object already written in this call is
     * deleted again, so a half-finished batch leaves nothing behind in the bucket.
     *
     * Call this only with validated files.
     */
    private List<String> uploadValidatedFiles(
            Request request,
            List<String> existingPaths,
            List<ValidatedFile> files) {

        List<String> allPaths = new ArrayList<>(existingPaths);
        List<String> responseUrls = new ArrayList<>();
        List<String> uploadedKeys = new ArrayList<>();

        String requestId = request.getRequestId();

        try {
            for (ValidatedFile f : files) {
                // nanoTime, not currentTimeMillis: a batch uploaded inside the same
                // millisecond would otherwise generate the same key twice and the
                // second file would overwrite the first.
                String key = "requests/" + requestId + "/helpRequestFiles/"
                        + requestId + "_" + System.nanoTime()
                        + "_" + f.cleanFileName();

                s3Client.putObject(
                        PutObjectRequest.builder()
                                .bucket(bucket)
                                .key(key)
                                .contentType(f.contentType())
                                .build(),
                        RequestBody.fromBytes(f.bytes())
                );

                uploadedKeys.add(key);

                String s3Path = "s3://" + bucket + "/" + key;

                allPaths.add(s3Path);
                responseUrls.add(buildFileUrlFromS3Path(s3Path));
            }
        } catch (Exception e) {
            for (String k : uploadedKeys) {
                try {
                    s3Client.deleteObject(
                            DeleteObjectRequest.builder()
                                    .bucket(bucket)
                                    .key(k)
                                    .build()
                    );
                } catch (Exception ex) {
                    logger.warn(
                            "Failed to clean up S3 object {}: {}",
                            k,
                            ex.getMessage()
                    );
                }
            }

            throw new RuntimeException("Failed to upload file", e);
        }

        request.setRequestDocumentLink(toJson(allPaths));
        requestRepository.save(request);

        return responseUrls;
    }

    /** Maps the raw map payload of uploadBase64Attachments onto the validated DTO. */
    private FileAttachmentDTO toFileAttachmentDTO(Map<String, String> file) {
        return new FileAttachmentDTO(
                file.get("fileName"),
                file.get("base64"),
                file.get("contentType")
        );
    }


    @Transactional
    public List<String> uploadBase64Attachments(
            String requesterId,
            String requestId,
            List<Map<String, String>> files,
            Locale locale
    ) {
        if (files == null || files.isEmpty()) {
            throw new InvalidRequestException("No files provided");
        }

        Request request = findActiveRequest(requesterId, requestId, locale);

        List<String> existing =
                parseAttachmentPaths(request.getRequestDocumentLink());

        List<String> validExisting = existing.stream()
                .filter(path -> doesFileExist(getKey(path)))
                .toList();

        List<FileAttachmentDTO> fileDTOs = files.stream()
                .map(this::toFileAttachmentDTO)
                .toList();

        List<ValidatedFile> validated =
                validateAttachments(fileDTOs, validExisting.size());

        return uploadValidatedFiles(request, existing, validated);
    }

        private void handleInPersonVolunteerMatching(Request savedRequest, RequestDTO requestDTO) {
                Integer requestTypeId =
                savedRequest.getRequestType() != null
                    ? savedRequest.getRequestType().getRequestTypeId()
                    : null;

                if (requestTypeId == null
                        || requestTypeId != RequestTypeEnum.IN_PERSON.getId()) {

                        logger.info(
                                "Skipping volunteer matching for requestId={}, requestTypeId={}",
                                savedRequest.getRequestId(),
                                requestTypeId
                        );

                        return;
                }

                Double latitude = requestDTO.getLatitude();
Double longitude = requestDTO.getLongitude();

if (latitude == null || longitude == null) {

    logger.info(
            "No coordinates available for requestId={}",
            savedRequest.getRequestId()
    );

    return;
}

                try {
                        RequestStatus pendingStatus =
        requestStatusRepository.findById(
                RequestStatusEnum.MATCHING_VOLUNTEER.getId()
        ).orElseThrow(() ->
                new IllegalStateException(
                        "MATCHING_VOLUNTEER status not found"
                )
        );

savedRequest.setRequestStatus(pendingStatus);
savedRequest.setLastUpdatedAt(ZonedDateTime.now());

requestRepository.save(savedRequest);

logger.info(
        "Request {} moved to MATCHING_VOLUNTEER",
        savedRequest.getRequestId()
);

                        StepFunctionInputDTO input =
                                StepFunctionInputDTO.builder()
                                        .requestId(savedRequest.getRequestId())

                                        .requesterId(savedRequest.getCreatorId())

                                        .requestTypeId(requestTypeId)

                                        .helpCategoryId(
                                                savedRequest.getHelpCategory() != null
                                                        ? savedRequest.getHelpCategory().getCatId()
                                                        : null
                                        )

                                        .helpCategoryName(
                                                savedRequest.getHelpCategory() != null
                                                        ? savedRequest.getHelpCategory().getCatName()
                                                        : null
                                        )

                                        .requestSubject(savedRequest.getRequestSubject())
                                        .requestDescription(savedRequest.getRequestDescription())

                                        .requestLocation(null)

                                        .latitude(requestDTO.getLatitude())
                                        .longitude(requestDTO.getLongitude())

                                        .volunteerLimit(10)
                                        .volunteerRadius(25.0)
                                        .distanceUnit("km")
                                        .build();

                        String executionArn =
                                stepFunctionService.startExecution(input);

                        logger.info(
                                "Volunteer matching workflow started for requestId={}, executionArn={}",
                                savedRequest.getRequestId(),
                                executionArn
                        );

                } catch (Exception ex) {

                        logger.warn(
                                "Volunteer matching workflow failed for requestId={}: {}",
                                savedRequest.getRequestId(),
                                ex.getMessage(),
                                ex
                        );
                }
        }

}
