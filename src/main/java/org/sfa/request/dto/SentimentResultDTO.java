package org.sfa.request.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * What the checkProfanity Lambda said about a request's subject and description.
 *
 * `code` is the single classification written to fraud_requests.ref_code, taken from
 * the sentiment_codes table:
 *   0 Good Request, 1 Foul Language, 2 Depressive or Suicidal, 3 Threatening
 *
 * The individual flags are kept for logging and for the eventual response to the
 * frontend; nothing persists them today.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SentimentResultDTO {

    public static final int CODE_GOOD = 0;
    public static final int CODE_PROFANITY = 1;
    public static final int CODE_DEPRESSIVE_OR_SUICIDAL = 2;
    public static final int CODE_THREATENING = 3;

    private int code;
    private boolean containsProfanity;
    private boolean containsDepressiveContent;
    private boolean containsSuicidalContent;
    private boolean containsThreateningContent;

    public boolean isGoodRequest() {
        return code == CODE_GOOD;
    }

    /** A clean result, used when the check is disabled or cannot be reached. */
    public static SentimentResultDTO good() {
        return new SentimentResultDTO(CODE_GOOD, false, false, false, false);
    }
}
