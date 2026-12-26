package com.gplanet.commerce.api.services;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.gplanet.commerce.api.configs.app.props.MaintenanceProperties;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Service class that runs the task set in {@code maintenance.task} on startup, after which the application stops.
 * <p>
 * It replaces {@link DemoDataResetScheduler} and {@link KeyRotationScheduler} where no instance is guaranteed to be
 * running at the scheduled time, e.g. on Google Cloud Run, which stops the idle ones: there, an external scheduler
 * starts the application with the task to run.
 * </p>
 *
 * @author Gustavo
 * @version 1.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "maintenance.task")
public class MaintenanceTaskRunner implements ApplicationRunner {

    private final MaintenanceProperties maintenanceProperties;
    private final DemoDataService demoDataService;
    private final KeyStoreService keyStoreService;

    /**
     * Runs the task. Unlike the schedulers it lets errors propagate, so the startup fails and the process ends with
     * a non-zero exit code, which marks the run as failed.
     *
     * @param args the command line arguments, which are not used
     */
    @Override
    public void run(ApplicationArguments args) {
        MaintenanceProperties.Task task = maintenanceProperties.getTask();
        log.info("Starting the maintenance task {}", task);
        switch (task) {
            case RESET_DEMO_DATA -> demoDataService.resetDemoData();
            case ROTATE_KEYS -> keyStoreService.rotateKeyPair();
        }
        log.info("Maintenance task {} completed", task);
    }
}
