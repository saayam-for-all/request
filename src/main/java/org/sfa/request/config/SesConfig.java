package org.sfa.request.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ses.SesClient;

/** The AWS SES client for {@code EmailNotificationServiceImpl}. Credentials come from the Lambda's role. */
@Configuration
public class SesConfig {

    @Bean
    public SesClient sesClient(@Value("${aws.region}") String region) {
        return SesClient.builder().region(Region.of(region)).build();
    }
}
