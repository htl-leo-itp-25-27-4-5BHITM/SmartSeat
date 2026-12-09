package at.htl.repository;

import io.smallrye.health.api.HealthGroup;
import io.smallrye.reactive.messaging.mqtt.MqttConnector;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.reactive.messaging.spi.Connector;

@HealthGroup("mqtt")
@ApplicationScoped
public class MqttHealth implements HealthCheck {
    @Inject
    @Connector("smallrye-mqtt")
    MqttConnector connector;

    @Override
    public HealthCheckResponse call() {
        boolean ready = connector.getReadiness().getChannels().stream()
                .anyMatch(channel -> "pico-data".equals(channel.getChannel()) && channel.isOk());
        return HealthCheckResponse.named("pico-data subscription").status(ready).build();
    }
}
