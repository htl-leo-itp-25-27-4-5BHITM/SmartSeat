package at.htl.repository;

import io.smallrye.reactive.messaging.mqtt.MqttConnector;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Liveness;
import org.eclipse.microprofile.reactive.messaging.spi.Connector;

/**
 * Detects a sensor consumer that ended for good. Only an application restart replaces it.
 * The connector reports the channel as alive from its first subscription until its stream ends,
 * so a lost broker connection does not count as stopped.
 */
@Liveness
@ApplicationScoped
public class SensorConsumerHealth implements HealthCheck {
    @Inject
    @Connector("smallrye-mqtt")
    MqttConnector connector;

    private volatile boolean started;

    /** Checks on arrival too, so that a consumer ending before the first probe is noticed. */
    void messageReceived() {
        if (!started) started = alive();
    }

    boolean stopped() {
        boolean alive = alive();
        if (alive) started = true;
        return started && !alive;
    }

    private boolean alive() {
        return connector.getLiveness().getChannels().stream()
                .anyMatch(channel -> "pico-data".equals(channel.getChannel()) && channel.isOk());
    }

    @Override
    public HealthCheckResponse call() {
        return HealthCheckResponse.named("pico-data consumer").status(!stopped()).build();
    }
}
