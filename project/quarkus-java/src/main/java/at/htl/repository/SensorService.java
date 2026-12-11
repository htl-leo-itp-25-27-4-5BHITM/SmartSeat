package at.htl.repository;

import at.htl.model.SensorMessage;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.smallrye.common.annotation.Blocking;
import io.smallrye.reactive.messaging.mqtt.MqttMessage;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.util.concurrent.CompletionStage;

@ApplicationScoped
public class SensorService {
    private static final Logger LOG = Logger.getLogger("at.htl.sensor");
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    @Inject SeatRepository seatRepository;
    @Inject SensorHealthService sensorHealthService;
    @Inject SensorHealthConfig sensorHealthConfig;

    @Incoming("pico-data")
    @Blocking
    public CompletionStage<Void> handleIncoming(MqttMessage<byte[]> message) {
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

        boolean accepted = observation.kind() == SensorMessage.Kind.MOTION
                ? seatRepository.updateSeatFromSensor(observation.id())
                : seatRepository.acceptHeartbeat(observation.id());

        if (!accepted) {
            LOG.warnf("Rejected sensor message for unknown seat %d", observation.id());
            return message.ack();
        }

        sensorHealthService.recordAccepted(observation.id(), !observation.legacy());
        if (observation.legacy()) {
            LOG.warnf("Accepted legacy flat motion for seat %d", observation.id());
        }
        sensorHealthService.publishCurrent();
        return message.ack();
    }
}
