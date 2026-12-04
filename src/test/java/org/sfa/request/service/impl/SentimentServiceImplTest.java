package org.sfa.request.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.sfa.request.dto.SentimentResultDTO;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.lambda.LambdaClient;
import software.amazon.awssdk.services.lambda.model.InvocationType;
import software.amazon.awssdk.services.lambda.model.InvokeRequest;
import software.amazon.awssdk.services.lambda.model.InvokeResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Talking to the checkProfanity Lambda: what gets sent, how the reply is read, how the
 * flags collapse into one code, and what happens when the call goes wrong.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SentimentServiceImplTest {

    @Mock private LambdaClient lambdaClient;

    private SentimentServiceImpl service;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String FUNCTION =
            "arn:aws:lambda:us-east-1:992382592437:function:checkProfanity";

    @BeforeEach
    void setUp() {
        service = new SentimentServiceImpl(lambdaClient, objectMapper);
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "functionName", FUNCTION);
    }

    /** The real Lambda answers with the result nested under "body" as an object. */
    private void lambdaAnswers(String bodyJson) {
        when(lambdaClient.invoke(any(InvokeRequest.class))).thenReturn(
                InvokeResponse.builder()
                        .statusCode(200)
                        .payload(SdkBytes.fromUtf8String(
                                "{\"statusCode\":200,\"headers\":{},\"body\":" + bodyJson + "}"))
                        .build());
    }

    private static String flags(boolean profanity, boolean depressive,
                                boolean suicidal, boolean threatening) {
        return "{\"0. Normal request\":false,"
                + "\"contains_profanity\":" + profanity + ",\"1. profanity\":[],"
                + "\"contains_depressive_content\":" + depressive + ","
                + "\"contains_suicidal_content\":" + suicidal + ","
                + "\"2. Depressive/Suicidal Content\":[],"
                + "\"contains_threatening_content\":" + threatening + ","
                + "\"3. Threatening Content\":[]}";
    }

    // ---------------- what we send ----------------

    @Test
    void sendsSubjectAndDescriptionNestedUnderBody() throws Exception {
        lambdaAnswers(flags(false, false, false, false));

        service.analyse("Hi", "I'm feeling sad and there is no hope");

        ArgumentCaptor<InvokeRequest> captor = ArgumentCaptor.forClass(InvokeRequest.class);
        verify(lambdaClient).invoke(captor.capture());
        InvokeRequest sent = captor.getValue();

        assertEquals(FUNCTION, sent.functionName());
        // RequestResponse, not Event: the answer decides which table the request goes to
        assertEquals(InvocationType.REQUEST_RESPONSE, sent.invocationType());

        var payload = objectMapper.readTree(sent.payload().asUtf8String());
        assertEquals("Hi", payload.get("body").get("subject").asText());
        assertEquals("I'm feeling sad and there is no hope",
                payload.get("body").get("description").asText());
    }

    @Test
    void nullTextIsSentAsEmptyStringsRatherThanNull() throws Exception {
        lambdaAnswers(flags(false, false, false, false));

        service.analyse(null, null);

        ArgumentCaptor<InvokeRequest> captor = ArgumentCaptor.forClass(InvokeRequest.class);
        verify(lambdaClient).invoke(captor.capture());
        var payload = objectMapper.readTree(captor.getValue().payload().asUtf8String());

        assertEquals("", payload.get("body").get("subject").asText());
        assertEquals("", payload.get("body").get("description").asText());
    }

    // ---------------- reading the reply ----------------

    @Test
    void cleanTextScoresZero() {
        lambdaAnswers(flags(false, false, false, false));

        SentimentResultDTO result = service.analyse("Hi", "Need help with groceries");

        assertEquals(SentimentResultDTO.CODE_GOOD, result.getCode());
        assertTrue(result.isGoodRequest());
    }

    @Test
    void profanityScoresOne() {
        lambdaAnswers(flags(true, false, false, false));

        SentimentResultDTO result = service.analyse("Hi", "bad words");

        assertEquals(SentimentResultDTO.CODE_PROFANITY, result.getCode());
        assertFalse(result.isGoodRequest());
        assertTrue(result.isContainsProfanity());
    }

    @Test
    void depressiveOrSuicidalScoresTwo() {
        lambdaAnswers(flags(false, true, false, false));
        assertEquals(SentimentResultDTO.CODE_DEPRESSIVE_OR_SUICIDAL,
                service.analyse("Hi", "sad, no hope").getCode());

        lambdaAnswers(flags(false, false, true, false));
        assertEquals(SentimentResultDTO.CODE_DEPRESSIVE_OR_SUICIDAL,
                service.analyse("Hi", "worse").getCode());
    }

    @Test
    void threateningScoresThree() {
        lambdaAnswers(flags(false, false, false, true));

        assertEquals(SentimentResultDTO.CODE_THREATENING,
                service.analyse("Hi", "threat").getCode());
    }

    /** ref_code holds one number, so the most serious signal has to win. */
    @Test
    void highestSeverityWinsWhenSeveralFlagsAreTrue() {
        lambdaAnswers(flags(true, true, true, true));
        assertEquals(SentimentResultDTO.CODE_THREATENING,
                service.analyse("Hi", "everything").getCode());

        lambdaAnswers(flags(true, true, false, false));
        assertEquals(SentimentResultDTO.CODE_DEPRESSIVE_OR_SUICIDAL,
                service.analyse("Hi", "swearing and sadness").getCode());
    }

    /** Some Lambdas return body as a JSON string rather than an object. */
    @Test
    void bodyGivenAsAJsonStringIsAlsoUnderstood() {
        String escaped = flags(false, false, false, true).replace("\"", "\\\"");
        when(lambdaClient.invoke(any(InvokeRequest.class))).thenReturn(
                InvokeResponse.builder()
                        .statusCode(200)
                        .payload(SdkBytes.fromUtf8String(
                                "{\"statusCode\":200,\"body\":\"" + escaped + "\"}"))
                        .build());

        assertEquals(SentimentResultDTO.CODE_THREATENING,
                service.analyse("Hi", "threat").getCode());
    }

    @Test
    void aBareResultWithNoEnvelopeIsAccepted() {
        when(lambdaClient.invoke(any(InvokeRequest.class))).thenReturn(
                InvokeResponse.builder()
                        .statusCode(200)
                        .payload(SdkBytes.fromUtf8String(flags(true, false, false, false)))
                        .build());

        assertEquals(SentimentResultDTO.CODE_PROFANITY,
                service.analyse("Hi", "bad words").getCode());
    }

    // ---------------- when things go wrong: fail open ----------------

    @Test
    void disabledMeansNoCallAndAGoodScore() {
        ReflectionTestUtils.setField(service, "enabled", false);

        SentimentResultDTO result = service.analyse("Hi", "anything");

        assertTrue(result.isGoodRequest());
        verify(lambdaClient, never()).invoke(any(InvokeRequest.class));
    }

    @Test
    void blankFunctionNameMeansNoCallAndAGoodScore() {
        ReflectionTestUtils.setField(service, "functionName", "");

        assertTrue(service.analyse("Hi", "anything").isGoodRequest());
        verify(lambdaClient, never()).invoke(any(InvokeRequest.class));
    }

    /**
     * Fail open on purpose: an outage in the sentiment service must not stop people
     * asking for help.
     */
    @Test
    void anInvocationFailureIsTreatedAsAGoodRequest() {
        when(lambdaClient.invoke(any(InvokeRequest.class)))
                .thenThrow(new RuntimeException("access denied"));

        assertTrue(service.analyse("Hi", "anything").isGoodRequest());
    }

    @Test
    void aLambdaThatThrewIsTreatedAsAGoodRequest() {
        when(lambdaClient.invoke(any(InvokeRequest.class))).thenReturn(
                InvokeResponse.builder()
                        .statusCode(200)
                        .functionError("Unhandled")
                        .payload(SdkBytes.fromUtf8String("{\"errorMessage\":\"KeyError: body\"}"))
                        .build());

        assertTrue(service.analyse("Hi", "anything").isGoodRequest());
    }

    @Test
    void unparseablePayloadIsTreatedAsAGoodRequest() {
        when(lambdaClient.invoke(any(InvokeRequest.class))).thenReturn(
                InvokeResponse.builder()
                        .statusCode(200)
                        .payload(SdkBytes.fromUtf8String("not json at all"))
                        .build());

        assertTrue(service.analyse("Hi", "anything").isGoodRequest());
    }
}
