package org.sfa.request.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.sfa.request.constant.SaayamStatusCode;
import org.sfa.request.dto.DeleteRequestDTO;
import org.sfa.request.dto.HelpCategoryDto;
import org.sfa.request.dto.RequestDTO;
import org.sfa.request.dto.RequestForDTO;
import org.sfa.request.dto.RequestKeyDTO;
import org.sfa.request.dto.RequestPriorityDTO;
import org.sfa.request.dto.RequestStatusDTO;
import org.sfa.request.dto.RequestTypeDTO;
import org.sfa.request.model.entity.Request;
import org.sfa.request.response.SaayamResponse;
import org.sfa.request.service.api.RequestService;
import org.sfa.request.service.impl.RequestServiceImpl;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.LocaleResolver;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Controller-layer tests for the three endpoints wired to Lambda handlers:
 * createRequest, getAdditionalFields and deleteRequest.
 *
 * Uses MockMvc standalone setup so no Spring context (and no database) is needed.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequestControllerApiTest {

    private static final String BASE = "/dev/requests/v1.0.0/requests";
    private static final String REQUEST_ID = "REQ-00-000-000-0001";
    private static final String REQUESTER = "SID-00-000-000-000-000-001";

    @Mock
    private RequestService requestService;
    @Mock
    private LocaleResolver localeResolver;
    @Mock
    private RequestServiceImpl requestServiceImpl;

    // Built explicitly rather than with @InjectMocks: RequestController takes both a
    // RequestService and a RequestServiceImpl, and RequestServiceImpl implements
    // RequestService, so @InjectMocks can bind either mock to the interface parameter.
    private RequestController requestController;

    private MockMvc mockMvc;
    // A mapper private to this test. Sharing ObjectMapperConfig's static instance
    // couples this class to the handler tests, which use the same instance and left
    // it in a state that produced empty response bodies here.
    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);

    @BeforeEach
    void setUp() {
        requestController =
                new RequestController(requestService, localeResolver, requestServiceImpl);

        MappingJackson2HttpMessageConverter jsonConverter =
                new MappingJackson2HttpMessageConverter(objectMapper);
        jsonConverter.setDefaultCharset(StandardCharsets.UTF_8);

        // defaultResponseCharacterEncoding is required: without it MockMvc returns an
        // empty string from getContentAsString() and every jsonPath assertion fails
        // with "json can not be null or empty", even though the body is correct.
        mockMvc = MockMvcBuilders.standaloneSetup(requestController)
                .setMessageConverters(jsonConverter)
                .defaultResponseCharacterEncoding(StandardCharsets.UTF_8)
                .build();
        when(localeResolver.resolveLocale(Mockito.any(HttpServletRequest.class)))
                .thenReturn(Locale.US);
    }

    private RequestDTO validRequestDto() {
        RequestDTO dto = new RequestDTO();
        dto.setRequesterId(REQUESTER);
        dto.setRequestSubject("Meal prep help");
        dto.setRequestDescription("Need help preparing meals");
        dto.setRequestLocation("San Jose, CA");
        dto.setIsCalamity(false);
        dto.setIsLeadVolunteer(0);
        dto.setRequestPriority(new RequestPriorityDTO(2));
        dto.setRequestType(new RequestTypeDTO(1));
        dto.setRequestFor(new RequestForDTO(1));
        dto.setRequestStatus(new RequestStatusDTO(1));
        HelpCategoryDto category = new HelpCategoryDto();
        category.setCatId("1.3.1");
        dto.setHelpCategory(category);
        return dto;
    }

    // ---------------- createRequest ----------------

    @Test
    void createRequest_returns201AndDelegatesToService() throws Exception {
        Request created = new Request();
        created.setRequestId(REQUEST_ID);
        when(requestService.createRequest(Mockito.anyString(), Mockito.any(RequestDTO.class),
                Mockito.any(Locale.class)))
                .thenReturn(SaayamResponse.success(SaayamStatusCode.REQUEST_CREATED, "created", created));

        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(validRequestDto())))
                .andReturn();

        assertEquals(201, result.getResponse().getStatus());
        MockMvcResultMatchers.jsonPath("$.success").value(true).match(result);
        MockMvcResultMatchers.jsonPath("$.data.requestId").value(REQUEST_ID).match(result);

        verify(requestService).createRequest(eq(REQUESTER), Mockito.any(RequestDTO.class),
                Mockito.any(Locale.class));
    }

    @Test
    void createRequest_missingRequiredFields_returns4xxOr5xxWithoutCallingService() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(result -> {
                    int status = result.getResponse().getStatus();
                    if (status == 200 || status == 201) {
                        throw new AssertionError("invalid payload should not succeed, got " + status);
                    }
                });

        verify(requestService, Mockito.never())
                .createRequest(Mockito.anyString(), Mockito.any(RequestDTO.class), Mockito.any(Locale.class));
    }

    // ---------------- getAdditionalFields ----------------

    @Test
    void getAdditionalFields_returnsReconstructedMap() throws Exception {
        Map<String, Object> additionalFields = new LinkedHashMap<>();
        additionalFields.put("1.3.1.A", List.of("1.3.1.A.3", "1.3.1.A.4"));
        additionalFields.put("1.3.1.D", "English");
        when(requestService.getAdditionalFieldsByRequestId(Mockito.anyString(), Mockito.any(Locale.class)))
                .thenReturn(SaayamResponse.success(SaayamStatusCode.SUCCESS, "found", additionalFields));

        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.post(BASE + "/additional-fields")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RequestKeyDTO(REQUEST_ID, null))))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        MockMvcResultMatchers.jsonPath("$.data['1.3.1.D']").value("English").match(result);
        MockMvcResultMatchers.jsonPath("$.data['1.3.1.A'][0]").value("1.3.1.A.3").match(result);
        MockMvcResultMatchers.jsonPath("$.data['1.3.1.A'][1]").value("1.3.1.A.4").match(result);

        verify(requestService).getAdditionalFieldsByRequestId(eq(REQUEST_ID), Mockito.any(Locale.class));
    }

    // ---------------- deleteRequest ----------------

    @Test
    void deleteRequest_passesRequestIdAndReasonToService() throws Exception {
        when(requestService.deleteRequest(Mockito.anyString(), Mockito.anyString(),
                Mockito.anyString(), Mockito.any(Locale.class)))
                .thenReturn(SaayamResponse.success(SaayamStatusCode.REQUEST_DELETED, "deleted", null));

        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.delete(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new DeleteRequestDTO(REQUEST_ID, REQUESTER, "Duplicate request"))))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        MockMvcResultMatchers.jsonPath("$.success").value(true).match(result);

        verify(requestService).deleteRequest(eq(REQUESTER), eq(REQUEST_ID), eq("Duplicate request"),
                Mockito.any(Locale.class));
    }

    @Test
    void deleteRequest_blankReason_doesNotReachService() throws Exception {
        mockMvc.perform(MockMvcRequestBuilders.delete(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new DeleteRequestDTO(REQUEST_ID, REQUESTER, "   "))))
                .andExpect(result -> {
                    if (result.getResponse().getStatus() == 200) {
                        throw new AssertionError("blank deletionReason should be rejected");
                    }
                });

        verify(requestService, Mockito.never())
                .deleteRequest(Mockito.anyString(), Mockito.anyString(), Mockito.anyString(),
                        Mockito.any(Locale.class));
    }
}
