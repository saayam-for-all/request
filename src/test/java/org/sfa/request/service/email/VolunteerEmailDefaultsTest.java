package org.sfa.request.service.email;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** A replacement plug-in switches the default off, so rows 17, 21 and 22 never edit existing code. */
class VolunteerEmailDefaultsTest {

    private final ApplicationContextRunner context =
            new ApplicationContextRunner().withUserConfiguration(VolunteerEmailDefaults.class);

    @Test
    void defaultsAreUsedUntilReplaced() {
        context.run(c -> {
            assertThat(c.getBean(VolunteerEmailPolicy.class)).isInstanceOf(VolunteerEmailDefaults.HasEmailAddress.class);
            assertThat(c.getBean(VolunteerEmailContent.class)).isInstanceOf(VolunteerEmailDefaults.PlainText.class);
            assertThat(c.getBean(VolunteerEmailFailureHandler.class)).isInstanceOf(VolunteerEmailDefaults.LogAndSkip.class);
        });
    }

    @Test
    void aReplacementTakesOver() {
        VolunteerEmailPolicy preferences = (volunteer, request) -> false;
        context.withBean(VolunteerEmailPolicy.class, () -> preferences).run(c -> {
            assertThat(c.getBeansOfType(VolunteerEmailPolicy.class)).hasSize(1);
            assertThat(c.getBean(VolunteerEmailPolicy.class)).isSameAs(preferences);
        });
    }
}
