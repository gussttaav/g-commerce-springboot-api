package com.gplanet.commerce.api.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import com.gplanet.commerce.api.configs.TestRedisConfiguration;
import com.gplanet.commerce.api.repositories.ProductRepository;
import com.gplanet.commerce.api.repositories.UserRepository;

/**
 * Starting the application with {@code maintenance.task} runs the task during the startup. It uses a database of its
 * own, because the task runs before any test method can clean the one that the other tests share.
 */
@SpringBootTest(properties = {
    "maintenance.task=reset-demo-data",
    "spring.datasource.url=jdbc:h2:mem:maintenance;DB_CLOSE_DELAY=-1"
})
@ActiveProfiles("test")
@Import(TestRedisConfiguration.class)
class MaintenanceTaskIntegrationTest {

    private static final long DEMO_USERS = 5;
    private static final long DEMO_PRODUCTS = 25;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProductRepository productRepository;

    @Test
    void startupRunsTheTask() {
        assertEquals(DEMO_USERS, userRepository.count());
        assertEquals(DEMO_PRODUCTS, productRepository.count());
        assertTrue(userRepository.existsByEmail("john@example.com"));
    }
}
