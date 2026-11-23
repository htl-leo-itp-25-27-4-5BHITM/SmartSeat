package at.htl.repository;

import at.htl.model.SensorMessage;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.smallrye.reactive.messaging.mqtt.MqttMessage;
import io.smallrye.common.annotation.Blocking;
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

    @Inject
    SeatRepository seatRepository;

    @Incoming("pico-data")
    @Blocking
    public CompletionStage<Void> handleIncoming(MqttMessage<byte[]> message) {
        if (message.isRetain()) {
            LOG.warn("Rejected retained motion observation");
        } else {
            SensorMessage observation = null;
            try {
                observation = SensorMessage.parse(JSON.readTree(message.getPayload()));
            } catch (IOException | IllegalArgumentException e) {
                // Do not print arbitrary payloads or exception messages containing payload data.
                LOG.warn("Rejected invalid motion observation");
            }
            if (observation != null) {
                LOG.infof("MQTT received: {\"id\":\"%d\",\"motion\":true}", observation.id());
                if (seatRepository.updateSeatFromSensor(observation.id())) {
                    LOG.infof("Seat %d: occupancy started/refreshed", observation.id());
                } else {
                    LOG.warnf("Rejected motion observation for unknown seat %d", observation.id());
                }
            }
        }
        // Invalid input is consumed deliberately so it cannot poison the channel.
        return message.ack();
    }
}
