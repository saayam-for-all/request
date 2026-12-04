package org.sfa.request.service.api;

import org.sfa.request.dto.SentimentResultDTO;

public interface SentimentService {

    /**
     * Classifies a request's text by invoking the checkProfanity Lambda.
     *
     * Never throws: if the check is disabled, times out or fails, the request is
     * treated as good so that an outage in the sentiment service cannot stop people
     * asking for help. Failures are logged.
     */
    SentimentResultDTO analyse(String subject, String description);
}
