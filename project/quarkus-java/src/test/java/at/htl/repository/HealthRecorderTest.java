package at.htl.repository;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static at.htl.repository.SensorHealthState.*;

@QuarkusTest
class HealthRecorderTest {
    @Inject HealthStore store;
    @Inject SensorHealthConfig config;
    @Inject EntityManager em;
    final Instant start = Instant.parse("2026-12-01T10:00:00Z");
    HealthRecorder recorder;

    @BeforeEach
    void init() {
        recorder = new HealthRecorder();
        recorder.clock = Clock.fixed(start, ZoneId.of("Europe/Vienna"));
        recorder.store = store;
        recorder.config = config;
        recorder.start(null);
    }

    @AfterEach
    void clear() {
        QuarkusTransaction.requiringNew().run(() -> {
            em.createQuery("delete from HealthInterval").executeUpdate();
            em.createQuery("delete from MonitoringCheckpoint").executeUpdate();
        });
        store.recover(Instant.now(), Instant.EPOCH);
    }

    @Test
    void transitionsAreSerializedAndDoNotDuplicateHeartbeats() {
        var service = new SensorHealthService();
        service.config = config;
        service.recorder = recorder;
        service.clock = recorder.clock;
        service.recordAccepted(1, false);
        assertTrue(rows().isEmpty());
        CompletableFuture.allOf(CompletableFuture.runAsync(() -> service.recordAccepted(1, true)),
                CompletableFuture.runAsync(() -> service.recordAccepted(1, true))).join();
        var evidence = Map.of(1L, new SensorHealthService.RuntimeState(start, true));
        recorder.record(evidence, null, start.plusSeconds(20));
        assertEquals(1, rows().size());
        recorder.record(evidence, null, start.plusSeconds(35));
        assertEquals(2, rows().size());
        recorder.record(evidence, 1L, start.plusSeconds(40));
        var intervals = rows();
        assertEquals(List.of("ONLINE","STALE","OFFLINE","ONLINE"), intervals.stream().map(i -> i.state).toList());
        assertEquals(start.plusSeconds(20), intervals.get(0).end);
        assertEquals(start.plusSeconds(35), intervals.get(1).end);
        assertNull(intervals.getLast().end);
    }

    @Test
    void failureAndRestartDoNotExtendObservedUptime() {
        recorder.record(Map.of(), 1L, start);
        recorder.record(Map.of(), null, start.plusSeconds(10));
        recorder.store = mock(HealthStore.class);
        doThrow(new IllegalStateException("test outage")).when(recorder.store).save(anyList(), any());
        recorder.record(Map.of(), 2L, start.plusSeconds(13));
        recorder.store = store;
        recorder.record(Map.of(), 1L, start.plusSeconds(30));
        assertEquals(start.plusSeconds(10), rows().getFirst().end);
        assertEquals(start.plusSeconds(30), rows().getLast().start);
        store.recover(start.plusSeconds(50), start);
        assertEquals(start.plusSeconds(30), rows().getLast().end);
    }

    @Test
    void cleanupClipsOpenAndClosedRangesAndDeletesExpiredOnes() {
        store.save(List.of(new HealthInterval(1, ONLINE, start), new HealthInterval(2, ONLINE, start),
                new HealthInterval(1, STALE, start.plusSeconds(1)),
                new HealthInterval(1, OFFLINE, start.plusSeconds(5))), null);
        Instant cutoff = start.plusSeconds(2);
        store.cleanup(cutoff);
        store.cleanup(cutoff);
        assertEquals(3, rows().size());
        assertEquals(cutoff, rows().getFirst().start);
        assertEquals(cutoff, rows().getLast().start);
        recorder.record(Map.of(), null, start.plus(Duration.ofDays(10)));
        assertTrue(rows().isEmpty());
    }

    List<HealthInterval> rows() {
        return store.between(start, start.plusSeconds(100));
    }
}
