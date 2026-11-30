package at.htl.repository;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.time.Duration;

@ApplicationScoped
public class SensorHealthConfig {
    @ConfigProperty(name = "smartseat.sensor.accept-flat-motion", defaultValue = "false")
    boolean acceptFlatMotion;

    @ConfigProperty(name = "smartseat.sensor.online-threshold", defaultValue = "PT20S")
    Duration onlineThreshold;

    @ConfigProperty(name = "smartseat.sensor.offline-threshold", defaultValue = "PT35S")
    Duration offlineThreshold;

    @ConfigProperty(name = "smartseat.sensor.device-liveness-interval", defaultValue = "PT10S")
    Duration deviceLivenessInterval;

    @ConfigProperty(name = "smartseat.sensor.liveness-safety-margin", defaultValue = "PT5S")
    Duration safetyMargin;

    @PostConstruct
    void validate() {
        if (!onlineThreshold.isPositive() || !offlineThreshold.isPositive()
                || !deviceLivenessInterval.isPositive() || !safetyMargin.isPositive()) {
            throw new IllegalStateException("Sensor health durations must be positive");
        }
        if (onlineThreshold.compareTo(offlineThreshold) >= 0) {
            throw new IllegalStateException("online threshold must be lower than offline threshold");
        }
        Duration required = deviceLivenessInterval.multipliedBy(3).plus(safetyMargin);
        if (offlineThreshold.compareTo(required) < 0) {
            throw new IllegalStateException("offline threshold must cover three liveness intervals plus the safety margin");
        }
    }

    boolean acceptsFlatMotion() {
        return acceptFlatMotion;
    }

    Duration onlineThreshold() {
        return onlineThreshold;
    }

    Duration offlineThreshold() {
        return offlineThreshold;
    }

    Duration deviceLivenessInterval() {
        return deviceLivenessInterval;
    }

    Duration safetyMargin() {
        return safetyMargin;
    }
}
