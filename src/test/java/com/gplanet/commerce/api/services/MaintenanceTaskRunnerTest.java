package com.gplanet.commerce.api.services;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;

import com.gplanet.commerce.api.configs.app.props.MaintenanceProperties;
import com.gplanet.commerce.api.configs.app.props.MaintenanceProperties.Task;

/**
 * Tests for {@link MaintenanceTaskRunner}: it runs only the task it is given, and reports its failure.
 */
@ExtendWith(MockitoExtension.class)
class MaintenanceTaskRunnerTest {

    @Mock
    private DemoDataService demoDataService;

    @Mock
    private KeyStoreService keyStoreService;

    @Test
    void resetsTheDemoData() {
        run(Task.RESET_DEMO_DATA);

        verify(demoDataService).resetDemoData();
        verifyNoInteractions(keyStoreService);
    }

    @Test
    void rotatesTheKeys() {
        run(Task.ROTATE_KEYS);

        verify(keyStoreService).rotateKeyPair();
        verifyNoInteractions(demoDataService);
    }

    @Test
    void failureOfTheTaskFailsTheRun() {
        IllegalStateException failure = new IllegalStateException("Database not available");
        doThrow(failure).when(demoDataService).resetDemoData();

        assertThatThrownBy(() -> run(Task.RESET_DEMO_DATA)).isSameAs(failure);
    }

    private void run(Task task) {
        MaintenanceProperties properties = new MaintenanceProperties();
        properties.setTask(task);
        new MaintenanceTaskRunner(properties, demoDataService, keyStoreService).run(new DefaultApplicationArguments());
    }
}
