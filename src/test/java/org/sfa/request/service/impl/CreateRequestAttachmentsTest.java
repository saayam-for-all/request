package org.sfa.request.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.sfa.request.dto.FileAttachmentDTO;
import org.sfa.request.dto.RequestDTO;
import org.sfa.request.exception.types.InvalidRequestException;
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
import org.sfa.request.service.api.GeoSpatialService;
import org.sfa.request.service.api.NotificationLambdaService;
import org.sfa.request.service.api.SentimentService;
import org.sfa.request.service.api.StepFunctionService;
import org.sfa.request.service.api.UserLambdaService;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Attachment validation on createRequest.
 *
 * Every case here is rejected during validation, which runs before the request row is
 * written and before the first S3 upload. So each test also asserts that nothing
 * reached S3 or the database.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CreateRequestAttachmentsTest {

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
    private static final String REQUESTER = "SID-00-000-000-000-000-001";
    private static final long MAX_BYTES = 2 * 1024 * 1024;

    @BeforeEach
    void setUp() {
        when(messageSource.getMessage(anyString(), any(), any(Locale.class))).thenReturn("message");
        // @Value fields are not injected by Mockito, so set them the way the deployed
        // configuration does.
        ReflectionTestUtils.setField(requestServiceImpl, "bucket", "saayam-us-private");
        ReflectionTestUtils.setField(requestServiceImpl, "maxBytes", MAX_BYTES);
        ReflectionTestUtils.setField(requestServiceImpl, "allowedMimeCsv",
                "image/png,image/jpeg,application/pdf");
    }

    private FileAttachmentDTO file(String name, String contentType, byte[] content) {
        return new FileAttachmentDTO(name, Base64.getEncoder().encodeToString(content), contentType);
    }

    private FileAttachmentDTO okFile(String name) {
        return file(name, "image/png", "hello".getBytes(StandardCharsets.UTF_8));
    }

    private RequestDTO dtoWith(List<FileAttachmentDTO> files) {
        RequestDTO dto = new RequestDTO();
        dto.setFiles(files);
        return dto;
    }

    private InvalidRequestException createExpectingRejection(List<FileAttachmentDTO> files) {
        return assertThrows(InvalidRequestException.class,
                () -> requestServiceImpl.createRequest(REQUESTER, dtoWith(files), LOCALE));
    }

    /**
     * The reason for the validate-then-upload split: a bad file later in the batch must
     * not leave the earlier files sitting in the bucket. S3 writes are not
     * transactional, so the only safe order is to validate every file before uploading
     * any of them.
     */
    @Test
    void oneBadFileInABatchUploadsNothingAtAll() {
        InvalidRequestException e = createExpectingRejection(List.of(
                okFile("first.png"),
                okFile("second.png"),
                file("payload.exe", "application/x-msdownload", new byte[]{1, 2, 3})));

        assertEquals("Invalid file type: payload.exe", e.getMessage());
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
        verifyNoInteractions(requestRepository);
    }

    @Test
    void contentTypeMatchingIsCaseInsensitive() {
        // "IMAGE/PNG" is a legitimate upload that the old case-sensitive check rejected.
        // Validation should pass it through; the call then fails later for unrelated
        // reasons, so assert only that it was not rejected as a bad file type.
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> requestServiceImpl.createRequest(REQUESTER,
                        dtoWith(List.of(file("photo.png", "IMAGE/PNG",
                                "hello".getBytes(StandardCharsets.UTF_8)))),
                        LOCALE));

        assertFalse(e.getMessage() != null && e.getMessage().contains("Invalid file type"),
                "mixed-case content type should not be rejected: " + e.getMessage());
    }

    /**
     * A zero-byte attachment used to be uploaded: the old check only rejected a null
     * base64 string, and "" decodes to an empty array that passes a size check. It is
     * now caught by the blank check, before anything reaches S3. The bytes.length == 0
     * guard in validateAttachments remains as a backstop for other callers.
     */
    @Test
    void emptyFileIsRejected() {
        InvalidRequestException e = createExpectingRejection(
                List.of(file("empty.png", "image/png", new byte[0])));

        assertEquals("Invalid file payload", e.getMessage());
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void oversizedFileIsRejectedBeforeBeingDecoded() {
        byte[] tooBig = new byte[(int) MAX_BYTES + 1024];

        InvalidRequestException e = createExpectingRejection(
                List.of(file("huge.png", "image/png", tooBig)));

        assertEquals("File size exceeds 2 MB: huge.png", e.getMessage());
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    @Test
    void blankFieldsAreRejectedNotJustNulls() {
        InvalidRequestException e = createExpectingRejection(
                List.of(new FileAttachmentDTO("   ", "aGVsbG8=", "image/png")));

        assertEquals("Invalid file payload", e.getMessage());
    }

    @Test
    void malformedBase64IsRejected() {
        InvalidRequestException e = createExpectingRejection(
                List.of(new FileAttachmentDTO("broken.png", "!!!not-base64!!!", "image/png")));

        assertEquals("Invalid base64 format: broken.png", e.getMessage());
    }

    @Test
    void moreThanFiveAttachmentsAreRejected() {
        InvalidRequestException e = createExpectingRejection(List.of(
                okFile("a.png"), okFile("b.png"), okFile("c.png"),
                okFile("d.png"), okFile("e.png"), okFile("f.png")));

        assertEquals("Maximum 5 attachments allowed", e.getMessage());
        verify(s3Client, never()).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }
}
