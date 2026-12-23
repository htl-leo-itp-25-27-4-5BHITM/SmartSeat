package at.htl.repository;

import at.htl.model.SensorMessage;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.reactive.messaging.mqtt.MqttMessage;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.health.Liveness;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

@ApplicationScoped
public class SensorService {
    private static final Logger LOG = Logger.getLogger("at.htl.sensor");
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    static final long SLOW = Duration.ofSeconds(1).toNanos();
    static final long PAUSE_AFTER_FAILURE = Duration.ofSeconds(5).toNanos();
    static final long PAUSE_AFTER_SUCCESS = Duration.ofSeconds(1).toNanos();

    @Inject SeatRepository seatRepository;
    @Inject SensorHealthService sensorHealthService;
    @Inject SensorHealthConfig sensorHealthConfig;
    @Inject @Liveness SensorConsumerHealth consumer;

    LongSupplier nanoTime = System::nanoTime;

    // Messages are processed one at a time, but not always on the same thread.
    private final Set<Long> failingSeats = ConcurrentHashMap.newKeySet();
    private volatile boolean snapshotFailing;
    private volatile Long discardUntil;

    @Incoming("pico-data")
    @Blocking
    public CompletionStage<Void> handleIncoming(MqttMessage<byte[]> message) {
        consumer.messageReceived();
        if (discarding()) return message.ack();

        if (message.isRetain()) {
            LOG.warn("Rejected retained sensor message");
            return message.ack();
        }

        SensorMessage observation;
        try {
            observation = SensorMessage.parse(JSON.readTree(message.getPayload()), sensorHealthConfig.acceptsFlatMotion());
        } catch (IOException | IllegalArgumentException e) {
            LOG.warn("Rejected invalid sensor message");
            return message.ack();
        }

        // An exception leaving this method would end the consumer until the application restarts.
        long started = nanoTime.getAsLong();
        boolean processed = process(observation);
        long finished = nanoTime.getAsLong();
        if (finished - started > SLOW) {
            // Waiting messages would count as current observations and could overflow the connector's buffer.
            discardUntil = finished + (processed ? PAUSE_AFTER_SUCCESS : PAUSE_AFTER_FAILURE);
            LOG.debug("Discarding waiting sensor messages after slow processing");
        }
        return message.ack();
    }

    private boolean discarding() {
        Long until = discardUntil;
        if (until == null) return false;
        if (nanoTime.getAsLong() - until < 0) return true;
        discardUntil = null;
        return false;
    }

    /** Returns false if processing failed. A rejected message counts as processed. */
    private boolean process(SensorMessage observation) {
        long seat = observation.id();
        boolean accepted;
        try {
            accepted = observation.kind() == SensorMessage.Kind.MOTION
                    ? seatRepository.updateSeatFromSensor(seat)
                    : seatRepository.acceptHeartbeat(seat);
            if (accepted) sensorHealthService.recordAccepted(seat, !observation.legacy());
        } catch (Exception failure) {
            logFailure(failingSeats.add(seat), "Processing failed", observation, failure);
            return false;
        }
        if (failingSeats.remove(seat)) LOG.infof("Processing recovered for seat %d", seat);
        if (!accepted) {
            LOG.warnf("Rejected sensor message for unknown seat %d", seat);
            return true;
        }
        if (observation.legacy()) LOG.warnf("Accepted legacy flat motion for seat %d", seat);

        try {
            sensorHealthService.publishCurrent();
        } catch (Exception failure) {
            logFailure(!snapshotFailing, "Realtime update failed", observation, failure);
            snapshotFailing = true;
            return false;
        }
        if (snapshotFailing) LOG.info("Realtime update recovered");
        snapshotFailing = false;
        return true;
    }

    // Exception messages can contain connection details, so only the types are logged.
    private static void logFailure(boolean first, String problem, SensorMessage observation, Exception failure) {
        Throwable cause = failure;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        LOG.logf(first ? Logger.Level.ERROR : Logger.Level.DEBUG, "%s for %s message of seat %d: %s, caused by %s",
                problem, observation.kind(), observation.id(),
                failure.getClass().getName(), cause.getClass().getName());
    }
}
