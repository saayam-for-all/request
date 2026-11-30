package org.sfa.request.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.sfa.request.dto.EnumsResponse;
import org.sfa.request.service.api.EnumService;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * Controller test for the enums endpoint. Standalone MockMvc, so no Spring context
 * and no database are needed.
 */
@ExtendWith(MockitoExtension.class)
class EnumControllerTest {

    @Mock
    private EnumService enumService;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        MappingJackson2HttpMessageConverter converter =
                new MappingJackson2HttpMessageConverter(objectMapper);
        converter.setDefaultCharset(StandardCharsets.UTF_8);

        mockMvc = MockMvcBuilders.standaloneSetup(new EnumController(enumService))
                .setMessageConverters(converter)
                .defaultResponseCharacterEncoding(StandardCharsets.UTF_8)
                .build();

        when(enumService.getAllEnums()).thenReturn(new EnumsResponse(
                Map.of(0, "SELF", 1, "OTHER"),
                Map.of(0, "LOW", 1, "MEDIUM", 2, "HIGH", 3, "CRITICAL"),
                Map.of(0, "CREATED", 1, "MATCHING_VOLUNTEER", 5, "DELETED"),
                Map.of(0, "IN_PERSON", 1, "REMOTE"),
                Map.of(0, "NO", 1, "YES")));
    }

    @Test
    void returnsAllFiveEnumsOnTheShortPath() throws Exception {
        MvcResult result = mockMvc.perform(MockMvcRequestBuilders.get("/enums")).andReturn();

        assertEquals(200, result.getResponse().getStatus());
        MockMvcResultMatchers.jsonPath("$.requestStatus['0']").value("CREATED").match(result);
        MockMvcResultMatchers.jsonPath("$.requestStatus['5']").value("DELETED").match(result);
        MockMvcResultMatchers.jsonPath("$.requestPriority['3']").value("CRITICAL").match(result);
        MockMvcResultMatchers.jsonPath("$.requestType['1']").value("REMOTE").match(result);
        MockMvcResultMatchers.jsonPath("$.requestFor['0']").value("SELF").match(result);
        MockMvcResultMatchers.jsonPath("$.requestIsLeadVolunteer['1']").value("YES").match(result);
    }

    @Test
    void theVersionedPathReturnsTheSameBody() throws Exception {
        MvcResult shortPath = mockMvc.perform(MockMvcRequestBuilders.get("/enums")).andReturn();
        MvcResult versioned = mockMvc.perform(
                MockMvcRequestBuilders.get("/dev/requests/v0.0.1/enums")).andReturn();

        assertEquals(200, versioned.getResponse().getStatus());
        assertEquals(shortPath.getResponse().getContentAsString(),
                versioned.getResponse().getContentAsString());
    }
}
