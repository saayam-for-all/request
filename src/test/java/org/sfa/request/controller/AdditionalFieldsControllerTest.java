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
import org.sfa.request.dto.RequestKeyDTO;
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
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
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
 * Controller test for POST /additional-fields. Standalone MockMvc, so no Spring
 * context and no database are needed.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AdditionalFieldsControllerTest {

    private static final String URL = "/dev/requests/v1.0.0/requests/additional-fields";
    private static final String REQUEST_ID = "REQ-00-000-000-0001";

    @Mock private RequestService requestService;
    @Mock private LocaleResolver localeResolver;
    @Mock private RequestServiceImpl requestServiceImpl;

    // Built by hand rather than with @InjectMocks: RequestController takes both a
    // RequestService and a RequestServiceImpl, and the impl implements the interface,
    // so @InjectMocks can bind either mock to the interface parameter.
    private RequestController requestController;

    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);

    @BeforeEach
    void setUp() {
        requestController = new RequestController(requestService, localeResolver, requestServiceImpl);

        MappingJackson2HttpMessageConverter jsonConverter =
                new MappingJackson2HttpMessageConverter(objectMapper);
        jsonConverter.setDefaultCharset(StandardCharsets.UTF_8);

        // defaultResponseCharacterEncoding is required, otherwise MockMvc hands back an
        // empty string and every jsonPath assertion fails with "json can not be null or empty".
        // standaloneSetup has no bean-validation provider unless one is supplied, so
        // @Valid on the request body would otherwise be ignored
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();

        mockMvc = MockMvcBuilders.standaloneSetup(requestController)
                .setMessageConverters(jsonConverter)
                .setValidator(validator)
                .defaultResponseCharacterEncoding(StandardCharsets.UTF_8)
                .build();

        when(localeResolver.resolveLocale(Mockito.any(HttpServletRequest.class))).thenReturn(Locale.US);
    }

    @Test
    void returnsTheReconstructedFields() throws Exception {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("1.3.1.A", List.of("1.3.1.A.3", "1.3.1.A.4"));
        fields.put("1.3.1.D", "English");
        when(requestService.getAdditionalFieldsByRequestId(Mockito.anyString(), Mockito.any(Locale.class)))
                .thenReturn(SaayamResponse.success(SaayamStatusCode.SUCCESS, "found", fields));

        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.post(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RequestKeyDTO(REQUEST_ID, null))))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        MockMvcResultMatchers.jsonPath("$.success").value(true).match(result);
        MockMvcResultMatchers.jsonPath("$.data['1.3.1.D']").value("English").match(result);
        MockMvcResultMatchers.jsonPath("$.data['1.3.1.A'][0]").value("1.3.1.A.3").match(result);
        MockMvcResultMatchers.jsonPath("$.data['1.3.1.A'][1]").value("1.3.1.A.4").match(result);

        verify(requestService).getAdditionalFieldsByRequestId(eq(REQUEST_ID), Mockito.any(Locale.class));
    }

    @Test
    void blankRequestIdIsRejectedWithoutCallingTheService() throws Exception {
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.post(URL)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"   \"}"))
                .andReturn();

        if (result.getResponse().getStatus() == 200) {
            throw new AssertionError("a blank requestId should not succeed");
        }
        verify(requestService, Mockito.never())
                .getAdditionalFieldsByRequestId(Mockito.anyString(), Mockito.any(Locale.class));
    }

    // ---------------- deleteRequest (JSON body only) ----------------

    @Test
    void deleteUsesTheJsonBodyAndNoPathParameters() throws Exception {
        when(requestService.deleteRequest(Mockito.anyString(), Mockito.anyString(),
                Mockito.anyString(), Mockito.any(Locale.class)))
                .thenReturn(SaayamResponse.success(SaayamStatusCode.REQUEST_DELETED, "deleted", null));

        MvcResult result = mockMvc.perform(MockMvcRequestBuilders
                        .delete("/dev/requests/v1.0.0/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new DeleteRequestDTO(
                                REQUEST_ID, "SID-00-000-000-000-000-001", "Duplicate request"))))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        MockMvcResultMatchers.jsonPath("$.success").value(true).match(result);
        verify(requestService).deleteRequest(eq("SID-00-000-000-000-000-001"), eq(REQUEST_ID),
                eq("Duplicate request"), Mockito.any(Locale.class));
    }

    @Test
    void deleteWithBlankCreatorIdIsRejected() throws Exception {
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders
                        .delete("/dev/requests/v1.0.0/requests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new DeleteRequestDTO(REQUEST_ID, "  ", "Duplicate request"))))
                .andReturn();

        if (result.getResponse().getStatus() == 200) {
            throw new AssertionError("a blank creatorId should not succeed");
        }
        verify(requestService, Mockito.never()).deleteRequest(Mockito.anyString(),
                Mockito.anyString(), Mockito.anyString(), Mockito.any(Locale.class));
    }
}
