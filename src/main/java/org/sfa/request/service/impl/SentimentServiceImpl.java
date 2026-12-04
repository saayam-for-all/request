package org.sfa.request.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.sfa.request.dto.SentimentResultDTO;
import org.sfa.request.service.api.SentimentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.lambda.LambdaClient;
import software.amazon.awssdk.services.lambda.model.InvocationType;
import software.amazon.awssdk.services.lambda.model.InvokeRequest;
import software.amazon.awssdk.services.lambda.model.InvokeResponse;

/**
 * Calls the checkProfanity Lambda and turns its answer into a single sentiment code.
 *
 * The Lambda is invoked synchronously (RequestResponse), unlike the notification
 * Lambda, because the result decides which table the request is written to.
 */
@Service
@RequiredArgsConstructor
public class SentimentServiceImpl implements SentimentService {

    private static final Logger logger = LoggerFactory.getLogger(SentimentServiceImpl.class);

    private final LambdaClient lambdaClient;
    private final ObjectMapper objectMapper;

    @Value("${sentiment.lambda.enabled:false}")
    private boolean enabled;

    @Value("${sentiment.lambda.function-name:}")
    private String functionName;

    @Override
    public SentimentResultDTO analyse(String subject, String description) {

        if (!enabled || functionName == null || functionName.isBlank()) {
            logger.info("Sentiment analysis is disabled - treating the request as good");
            return SentimentResultDTO.good();
        }

        try {
            String payload = buildPayload(subject, description);

            InvokeResponse response = lambdaClient.invoke(InvokeRequest.builder()
                    .functionName(functionName)
                    .invocationType(InvocationType.REQUEST_RESPONSE)
                    .payload(SdkBytes.fromUtf8String(payload))
                    .build());

            // A Lambda that threw sets this header; the payload is then an error object
            // rather than the result, so do not try to read flags out of it.
            if (response.functionError() != null) {
                logger.error("checkProfanity returned a function error ({}): {}",
                        response.functionError(), response.payload().asUtf8String());
                return SentimentResultDTO.good();
            }

            return parse(response.payload().asUtf8String());

        } catch (Exception e) {
            // Deliberately fail open: a sentiment outage must not block request creation.
            logger.error("Sentiment analysis failed, treating the request as good: {}",
                    e.getMessage(), e);
            return SentimentResultDTO.good();
        }
    }

    /**
     * The Lambda expects an API-Gateway-shaped event whose body holds the two fields:
     * {"body": {"subject": "...", "description": "..."}}
     */
    private String buildPayload(String subject, String description) throws Exception {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("subject", subject == null ? "" : subject);
        body.put("description", description == null ? "" : description);

        ObjectNode event = objectMapper.createObjectNode();
        event.set("body", body);

        return objectMapper.writeValueAsString(event);
    }

    /**
     * Reads the flags out of the Lambda's response.
     *
     * The response is an API-Gateway-shaped envelope with the result under "body".
     * Depending on how the Lambda was written, "body" is either a nested object or a
     * string holding JSON, so both are handled. A bare result object with no envelope
     * is accepted too.
     */
    private SentimentResultDTO parse(String rawPayload) throws Exception {
        JsonNode root = objectMapper.readTree(rawPayload);
        JsonNode body = root.has("body") ? root.get("body") : root;

        if (body.isTextual()) {
            body = objectMapper.readTree(body.asText());
        }

        boolean profanity = body.path("contains_profanity").asBoolean(false);
        boolean depressive = body.path("contains_depressive_content").asBoolean(false);
        boolean suicidal = body.path("contains_suicidal_content").asBoolean(false);
        boolean threatening = body.path("contains_threatening_content").asBoolean(false);

        int code = toCode(profanity, depressive, suicidal, threatening);

        logger.info("Sentiment analysis result: code={} profanity={} depressive={} "
                        + "suicidal={} threatening={}",
                code, profanity, depressive, suicidal, threatening);

        return new SentimentResultDTO(code, profanity, depressive, suicidal, threatening);
    }

    /**
     * Collapses the flags into the one code that fraud_requests.ref_code can hold.
     *
     * Highest severity wins, so a request that is both threatening and profane is
     * recorded as threatening - the more serious signal is never hidden by a milder one.
     */
    private int toCode(boolean profanity, boolean depressive,
                       boolean suicidal, boolean threatening) {
        if (threatening) {
            return SentimentResultDTO.CODE_THREATENING;
        }
        if (depressive || suicidal) {
            return SentimentResultDTO.CODE_DEPRESSIVE_OR_SUICIDAL;
        }
        if (profanity) {
            return SentimentResultDTO.CODE_PROFANITY;
        }
        return SentimentResultDTO.CODE_GOOD;
    }
}
