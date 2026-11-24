package at.htl.repository;

import at.htl.repository.dto.SeatInformationDTO;
import at.htl.sockets.SeatWebSocket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SensorHealthServiceTest {
    private final SensorHealthService service = new SensorHealthService();
    private final SensorHealthConfig config = new SensorHealthConfig();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-23T10:00:00Z"));
    private final SeatRepository seats = mock(SeatRepository.class);
    private final SeatWebSocket socket = mock(SeatWebSocket.class);

    @BeforeEach
    void setup() {
        config.acceptFlatMotion = false;
        config.onlineThreshold = Duration.ofSeconds(20);
        config.offlineThreshold = Duration.ofSeconds(35);
        config.deviceLivenessInterval = Duration.ofSeconds(10);
        config.safetyMargin = Duration.ofSeconds(5);
        service.clock = clock;
        service.config = config;
        service.seatRepository = seats;
        service.webSocket = socket;
        when(seats.getAllSeats()).thenReturn(List.of(
                new SeatInformationDTO(1, "Koje <Nord>", true, "FREE", "1OG", "Left", null, null, null)));
    }

    @Test
    void derivesEveryBoundaryAndRecoversImmediately() {
        assertEquals(SensorHealthState.UNKNOWN, service.stateFor(1));
        service.recordAccepted(1, true);
        assertEquals(SensorHealthState.ONLINE, service.stateFor(1));
        Instant first = service.lastSeenAt(1);

        clock.advanceSeconds(20);
        assertEquals(SensorHealthState.ONLINE, service.stateFor(1));
        clock.advanceSeconds(1);
        assertEquals(SensorHealthState.STALE, service.stateFor(1));
        clock.advanceSeconds(14);
        assertEquals(SensorHealthState.STALE, service.stateFor(1));
        clock.advanceSeconds(1);
        assertEquals(SensorHealthState.OFFLINE, service.stateFor(1));

        service.recordAccepted(1, true);
        assertEquals(SensorHealthState.ONLINE, service.stateFor(1));
        assertTrue(service.lastSeenAt(1).isAfter(first));
    }

    @Test
    void compatibilityStartsOnlineAndFirstEnvelopeEnablesAgeing() {
        config.acceptFlatMotion = true;
        assertEquals(SensorHealthState.ONLINE, service.stateFor(1));
        assertNull(service.lastSeenAt(1));
        service.recordAccepted(1, false);
        clock.advanceSeconds(100);
        assertEquals(SensorHealthState.ONLINE, service.stateFor(1));
        assertFalse(service.hasSeenEnvelope(1));
        service.recordAccepted(1, true);
        assertTrue(service.hasSeenEnvelope(1));
        assertEquals(SensorHealthState.ONLINE, service.stateFor(1));
        clock.advanceSeconds(36);
        assertEquals(SensorHealthState.OFFLINE, service.stateFor(1));
    }

    @Test
    void scheduledEvaluationBroadcastsOnlyAStateTransition() {
        service.recordAccepted(1, true);
        service.publishCurrent();
        clearInvocations(socket);
        clock.advanceSeconds(20);
        service.evaluateAgeTransitions();
        verifyNoInteractions(socket);
        clock.advanceSeconds(1);
        service.evaluateAgeTransitions();
        verify(socket).broadcastSeatUpdate();
        clearInvocations(socket);
        service.evaluateAgeTransitions();
        verifyNoInteractions(socket);
    }

    @Test
    void validatesThresholdRelationshipAndPositiveMargin() {
        config.validate();
        config.offlineThreshold = Duration.ofSeconds(34);
        assertThrows(IllegalStateException.class, config::validate);
        config.offlineThreshold = Duration.ofSeconds(35);
        config.safetyMargin = Duration.ZERO;
        assertThrows(IllegalStateException.class, config::validate);
        config.safetyMargin = Duration.ofSeconds(5);
        config.onlineThreshold = Duration.ofSeconds(35);
        assertThrows(IllegalStateException.class, config::validate);
    }

    private static final class MutableClock extends Clock {
        private Instant instant;
        private MutableClock(Instant instant) { this.instant = instant; }
        void advanceSeconds(long seconds) { instant = instant.plusSeconds(seconds); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return instant; }
    }
}
