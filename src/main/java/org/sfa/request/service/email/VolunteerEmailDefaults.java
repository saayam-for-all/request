package org.sfa.request.service.email;

import lombok.extern.slf4j.Slf4j;
import org.sfa.request.model.entity.Request;
import org.sfa.request.repository.projection.MatchedVolunteerRow;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * Default plug-ins. Each one is used only while nobody has written a replacement: adding a
 * {@code @Component} that implements the same interface switches the default off.
 */
@Configuration
public class VolunteerEmailDefaults {

    @Bean
    @ConditionalOnMissingBean(VolunteerEmailPolicy.class)
    public VolunteerEmailPolicy defaultVolunteerEmailPolicy() {
        return new HasEmailAddress();
    }

    @Bean
    @ConditionalOnMissingBean(VolunteerEmailContent.class)
    public VolunteerEmailContent defaultVolunteerEmailContent() {
        return new PlainText();
    }

    @Bean
    @ConditionalOnMissingBean(VolunteerEmailFailureHandler.class)
    public VolunteerEmailFailureHandler defaultVolunteerEmailFailureHandler() {
        return new LogAndSkip();
    }

    /** Until row 22: everyone with an email address. This is Srinivas's original rule. */
    public static class HasEmailAddress implements VolunteerEmailPolicy {
        @Override
        public boolean shouldEmail(MatchedVolunteerRow volunteer, Request request) {
            return StringUtils.hasText(volunteer.getEmailAddress());
        }
    }

    /** Until row 21: plain text, no link. */
    public static class PlainText implements VolunteerEmailContent {
        @Override
        public Email build(Request request, MatchedVolunteerRow volunteer) {
            String category = request.getHelpCategory() != null ? request.getHelpCategory().getCatName() : null;
            String body = "Someone needs help that matches your skills.\n\n"
                    + "Request: " + request.getRequestSubject() + "\n"
                    + (StringUtils.hasText(category) ? "Category: " + category + "\n" : "")
                    + "Request ID: " + request.getRequestId() + "\n\n"
                    + "Log in to Saayam to accept or deny it.";
            return new Email("New help request: " + request.getRequestSubject(), body);
        }
    }

    /** Until row 17: log it and move on. Nothing records the skipped volunteer yet. */
    @Slf4j
    public static class LogAndSkip implements VolunteerEmailFailureHandler {
        @Override
        public void onFailure(String requestId, MatchedVolunteerRow volunteer, Exception error) {
            log.warn("Email to volunteer {} for request {} failed and was skipped: {}",
                    volunteer.getUserId(), requestId, error.getMessage());
        }
    }
}
