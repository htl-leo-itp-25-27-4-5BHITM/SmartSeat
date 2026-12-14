package at.htl.repository;

import at.htl.sockets.SeatWebSocket;
import io.quarkus.scheduler.Scheduled;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@ApplicationScoped
public class SensorHealthService {
    record RuntimeState(Instant lastSeenAt, boolean envelopeSeen) {}

    @Inject HealthRecorder recorder;
    @Inject Clock clock;
    @Inject SensorHealthConfig config;
    @Inject SeatRepository seatRepository;
    @Inject SeatWebSocket webSocket;

    private final Map<Long, RuntimeState> runtime = new ConcurrentHashMap<>();
    private final Map<Long, SensorHealthState> publishedStates = new ConcurrentHashMap<>();

    public synchronized void recordAccepted(long seatId, boolean envelope) {
        Instant now = clock.instant();
        if (recorder != null && (envelope || hasSeenEnvelope(seatId))) recorder.record(runtime, seatId, now);
        runtime.compute(seatId, (ignored, old) ->
                new RuntimeState(now, envelope || (old != null && old.envelopeSeen())));
    }

    public void publishCurrent() {
        if (webSocket != null) webSocket.broadcastSeatUpdate();
        seatRepository.getAllSeats().forEach(seat ->
                publishedStates.put(seat.id(), stateFor(seat.id())));
    }

    public SensorHealthState stateFor(long seatId) {
        RuntimeState state = runtime.get(seatId);
        if (config.acceptsFlatMotion() && (state == null || !state.envelopeSeen())) {
            return SensorHealthState.ONLINE;
        }
        if (state == null) return SensorHealthState.UNKNOWN;
        Duration age = Duration.between(state.lastSeenAt(), clock.instant());
        if (age.isNegative() || age.compareTo(config.onlineThreshold()) <= 0) return SensorHealthState.ONLINE;
        if (age.compareTo(config.offlineThreshold()) <= 0) return SensorHealthState.STALE;
        return SensorHealthState.OFFLINE;
    }

    public Instant lastSeenAt(long seatId) {
        RuntimeState state = runtime.get(seatId);
        return state == null ? null : state.lastSeenAt();
    }

    public boolean hasSeenEnvelope(long seatId) {
        RuntimeState state = runtime.get(seatId);
        return state != null && state.envelopeSeen();
    }

    @Scheduled(every = "1s")
    synchronized void evaluateAgeTransitions() {
        if (recorder != null) recorder.record(runtime, null, clock.instant());
        boolean changed = false;
        for (var seat : seatRepository.getAllSeats()) {
            SensorHealthState current = stateFor(seat.id());
            SensorHealthState previous = publishedStates.put(seat.id(), current);
            if (previous != null && previous != current) changed = true;
        }
        if (changed && webSocket != null) webSocket.broadcastSeatUpdate();
    }
}
