package com.gplanet.commerce.api.configs.app.props;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import lombok.Getter;
import lombok.Setter;

/**
 * Configuration properties of the one-off maintenance runs: an application started with {@code maintenance.task}
 * runs that task and stops, instead of serving requests.
 *
 * @author Gustavo
 * @version 1.0
 */
@ConfigurationProperties(prefix = "maintenance")
@Component
@Getter
@Setter
public class MaintenanceProperties {

    /**
     * The task to run before stopping. Not set by default, so the application serves requests as usual.
     */
    private Task task;

    /**
     * The maintenance tasks, set in kebab case, e.g. {@code reset-demo-data}.
     */
    public enum Task {

        /** Replaces all the data with the demo data and ends every session. */
        RESET_DEMO_DATA,

        /** Activates a new RSA signing key and retires the previous one. */
        ROTATE_KEYS
    }
}
