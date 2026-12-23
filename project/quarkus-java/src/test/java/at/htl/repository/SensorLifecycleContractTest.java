package at.htl.repository;

import at.htl.model.Duration;
import at.htl.model.History;
import at.htl.model.Seat;
import at.htl.sockets.SeatWebSocket;
import io.netty.handler.codec.mqtt.MqttQoS;
import io.smallrye.reactive.messaging.mqtt.MqttMessage;
import jakarta.enterprise.event.Event;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real ingestion and lifecycle, with only persistence, clock and socket boundaries mocked. */
class SensorLifecycleContractTest {
    private final SeatRepository repository = new SeatRepository();
    private final SensorService service = new SensorService();
    private final SensorHealthService health = mock(SensorHealthService.class);
    private final SensorHealthConfig healthConfig = new SensorHealthConfig();
    private final EntityManager em = mock(EntityManager.class);
    private final Clock clock = mock(Clock.class);
    private final Seat seat = new Seat();
    private final Instant start = Instant.parse("2026-10-19T08:00:00Z");

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        seat.setId(1L);
        repository.em = em;
        repository.clock = clock;
        repository.ws = mock(SeatWebSocket.class);
        repository.seatChanges = mock(Event.class);
        doAnswer(invocation -> {
            repository.publishCommittedChange(invocation.getArgument(0));
            return null;
        }).when(repository.seatChanges).fire(any());
        service.seatRepository = repository;
        service.sensorHealthService = health;
        healthConfig.acceptFlatMotion = true;
        service.sensorHealthConfig = healthConfig;
        service.consumer = mock(SensorConsumerHealth.class);
        service.nanoTime = () -> 0;
        when(em.find(Seat.class, 1L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(seat);
        TypedQuery<Long> candidates = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(candidates);
        when(candidates.setParameter(eq("threshold"), any(Instant.class))).thenReturn(candidates);
        when(candidates.getResultList()).thenReturn(List.of(1L));
        when(em.find(Duration.class, 1)).thenReturn(new Duration(35));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    private void at(int seconds) {
        when(clock.instant()).thenReturn(start.plusSeconds(seconds));
    }

    private void deliver(SensorService target, String payload, boolean retained) {
        target.handleIncoming(MqttMessage.of("pico-data", payload.getBytes(StandardCharsets.UTF_8),
                MqttQoS.AT_LEAST_ONCE, retained)).toCompletableFuture().join();
    }

    private void motion() {
        deliver(service, "{\"id\":\"1\",\"motion\":true}", false);
    }

    private void heartbeat() {
        deliver(service, "{\"messageType\":\"heartbeat\",\"data\":{\"id\":\"1\"}}", false);
    }

    @Test
    void continuousFiveSecondRefreshesPreserveOneIntervalAndReleaseAtDeadline() {
        for (int seconds = 0; seconds <= 70; seconds += 5) {
            at(seconds);
            motion();
            motion(); // QoS 1 duplicate delivery.
            repository.checkInactiveSeats();
            assertFalse(seat.getStatus());
            assertEquals(start, seat.getOccupiedSince());
        }
        verify(em, never()).persist(any());
        at(104);
        repository.checkInactiveSeats();
        assertFalse(seat.getStatus());
        at(105);
        repository.checkInactiveSeats();
        repository.checkInactiveSeats();
        assertTrue(seat.getStatus());
        assertNull(seat.getOccupiedSince());
        var history = ArgumentCaptor.forClass(History.class);
        verify(em, times(1)).persist(history.capture());
        assertEquals(105, history.getValue().getTimePassed());
        verify(repository.ws).broadcastSeatUpdate();
    }

    @Test
    void rejectedMessagesNeitherReleaseNorExtendExistingOccupancy() {
        at(0);
        motion();
        at(34);
        for (String payload : new String[]{"{", "{\"id\":1,\"motion\":false}",
                "{\"id\":1,\"status\":false}", "{\"id\":999,\"motion\":true}"}) {
            deliver(service, payload, false);
        }
        deliver(service, "{\"id\":1,\"motion\":true}", true);
        assertFalse(seat.getStatus());
        assertEquals(start, seat.getOccupiedSince());
        at(35);
        repository.checkInactiveSeats();
        assertTrue(seat.getStatus());
        verify(em).persist(any(History.class));
    }

    @Test
    void newConsumerCannotResurrectOccupancyFromRetainedMotion() {
        at(0);
        motion();
        at(35);
        repository.checkInactiveSeats();
        SensorService resubscribed = new SensorService();
        resubscribed.seatRepository = repository;
        resubscribed.sensorHealthService = health;
        resubscribed.sensorHealthConfig = healthConfig;
        resubscribed.consumer = mock(SensorConsumerHealth.class);
        resubscribed.nanoTime = () -> 0;
        at(36);
        deliver(resubscribed, "{\"id\":1,\"motion\":true}", true);
        assertTrue(seat.getStatus());
        assertNull(seat.getOccupiedSince());
        // A genuinely current non-retained observation is still processed.
        deliver(resubscribed, "{\"id\":1,\"motion\":true}", false);
        assertFalse(seat.getStatus());
        assertEquals(start.plusSeconds(36), seat.getOccupiedSince());
    }

    @Test
    void firstHeartbeatConfirmsAvailabilityWithoutMutatingOccupancyIntervalsOrHistory() {
        at(0);
        assertEquals("UNKNOWN", seat.occupancyState());
        deliver(service, "{\"messageType\":\"heartbeat\",\"data\":{\"id\":\"1\"}}", true);
        assertEquals("UNKNOWN", seat.occupancyState());
        heartbeat();
        assertEquals("FREE", seat.occupancyState());
        assertNull(seat.getOccupiedSince());
        verify(em, never()).persist(any());
        verify(health).recordAccepted(1L, true);

        at(1);
        motion();
        assertFalse(seat.getStatus());
        at(20);
        heartbeat();
        assertFalse(seat.getStatus());
        assertEquals(start.plusSeconds(1), seat.getOccupiedSince());
        assertEquals(start.plusSeconds(1), seat.getLastAcceptedOccupancy());
        verify(em, never()).persist(any());
    }
}
