package com.gplanet.commerce.api.configs;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.StandardEnvironment;

/**
 * Tests for the {@code cloud} profile, used on Google Cloud Run.
 */
class CloudProfileTest {

    @Test
    void listensOnThePortOfThePlatformBehindItsProxy() {
        ConfigurableEnvironment environment = cloudEnvironment("PORT=9090");

        assertThat(environment.getProperty("server.port")).isEqualTo("9090");
        assertThat(environment.getProperty("server.forward-headers-strategy")).isEqualTo("native");
        assertThat(environment.containsProperty("server.ssl.key-store")).isFalse();
    }

    @Test
    void encryptsTheConnectionsToTheDatabaseAndRedis() {
        ConfigurableEnvironment environment = cloudEnvironment("MYSQL_HOST=db.example.com:4000");

        assertThat(environment.getProperty("spring.datasource.url"))
                .startsWith("jdbc:mysql://db.example.com:4000/shopping?")
                .contains("sslMode=VERIFY_IDENTITY");
        assertThat(environment.getProperty("spring.data.redis.ssl.enabled")).isEqualTo("true");
    }

    @Test
    void leavesTheScheduledTasksToTheExternalScheduler() {
        ConfigurableEnvironment environment = cloudEnvironment(
                "OAUTH2_KEY_ROTATION_ENABLED=true", "DEMO_RESET_ENABLED=true");

        assertThat(environment.getProperty("oauth2.key-rotation.enabled")).isEqualTo("false");
        assertThat(environment.getProperty("demo.reset.enabled")).isEqualTo("false");
    }

    private static ConfigurableEnvironment cloudEnvironment(String... variables) {
        ConfigurableEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        TestPropertyValues.of(variables).and("spring.profiles.active=cloud").applyTo(environment);
        ConfigDataEnvironmentPostProcessor.applyTo(environment);
        return environment;
    }
}
