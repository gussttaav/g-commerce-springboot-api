package com.gplanet.commerce.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

import com.gplanet.commerce.api.services.MaintenanceTaskRunner;

/**
 * Main entry point for the Spring Boot Commerce API application.
 */
@SpringBootApplication
public class CommerceApiApplication {

    /**
     * Starts the Spring Boot application. If it was started to run a maintenance task, which has finished by the time
     * the startup ends, the application is stopped.
     *
     * @param args command line arguments
     */
    @SuppressWarnings("PMD.CloseResource") // Otherwise it stays open to serve requests
    public static void main(String[] args) {
        ConfigurableApplicationContext context = SpringApplication.run(CommerceApiApplication.class, args);
        if (context.getBeanProvider(MaintenanceTaskRunner.class).getIfAvailable() != null) {
            context.close();
        }
    }

}
