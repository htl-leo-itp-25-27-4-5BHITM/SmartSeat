package at.htl.repository;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class SensorRepositoryTransactionTest {
    @Inject SeatRepository repository;
    @Inject SensorHealthConfig config;

    @Test
    void sensorLookupActivatesItsOwnTransactionOnWorkerThread() {
        boolean configured = CompletableFuture.supplyAsync(() -> repository.sensorExists(1L)).join();
        boolean unknown = CompletableFuture.supplyAsync(() -> repository.sensorExists(999L)).join();

        assertTrue(configured);
        assertFalse(unknown);
    }

    @Test
    void injectedConfigurationIsReadThroughTheCdiProxy() {
        assertTrue(config.acceptsFlatMotion());
        assertEquals(Duration.ofSeconds(20), config.onlineThreshold());
        assertEquals(Duration.ofSeconds(35), config.offlineThreshold());
        assertEquals(Duration.ofSeconds(10), config.deviceLivenessInterval());
        assertEquals(Duration.ofSeconds(5), config.safetyMargin());
    }
}
