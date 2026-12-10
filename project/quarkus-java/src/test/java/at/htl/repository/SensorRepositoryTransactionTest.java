package at.htl.repository;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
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
    @Inject EntityManager em;

    @Test
    void firstHeartbeatConfirmsASeatAcrossTransactionsAndIncludesItInFreeCounts() {
        long countBefore = repository.getUnoccupiedCount();
        long floorCountBefore = repository.getUnoccupiedByFloor("2OG");
        assertEquals("UNKNOWN", seatFiveState());

        try {
            assertTrue(CompletableFuture.supplyAsync(() -> repository.acceptHeartbeat(5L)).join());
            assertFalse(CompletableFuture.supplyAsync(() -> repository.acceptHeartbeat(999L)).join());

            assertEquals("FREE", seatFiveState());
            assertEquals(countBefore + 1, repository.getUnoccupiedCount());
            assertEquals(floorCountBefore + 1, repository.getUnoccupiedByFloor("2OG"));
        } finally {
            QuarkusTransaction.requiringNew().run(() -> em.createQuery(
                    "update Seat s set s.freeStateConfirmed = false where s.id = 5").executeUpdate());
        }
    }

    private String seatFiveState() {
        return QuarkusTransaction.requiringNew().call(() -> repository.getSeatByFloor("2OG").stream()
                .filter(seat -> seat.id() == 5L).findFirst().orElseThrow().state());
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
