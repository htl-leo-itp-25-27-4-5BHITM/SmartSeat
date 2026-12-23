package at.htl.repository;

import io.smallrye.reactive.messaging.health.HealthReport;
import io.smallrye.reactive.messaging.mqtt.MqttConnector;
import org.eclipse.microprofile.health.HealthCheckResponse.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.eclipse.microprofile.health.HealthCheckResponse.Status.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class SensorConsumerHealthTest {
    private final MqttConnector connector = mock(MqttConnector.class);
    private final SensorConsumerHealth consumer = new SensorConsumerHealth();
    private final MqttHealth mqtt = new MqttHealth();

    @BeforeEach
    void setup() {
        consumer.connector = connector;
        mqtt.connector = connector;
        mqtt.consumer = consumer;
    }

    private void expect(boolean connected, boolean alive, Status liveness, Status group) {
        when(connector.getReadiness()).thenReturn(report(connected));
        when(connector.getLiveness()).thenReturn(report(alive));
        assertEquals(liveness, consumer.call().getStatus());
        assertEquals(group, mqtt.call().getStatus());
    }

    private static HealthReport report(boolean ok) {
        return HealthReport.builder().add("pico-data", ok).build();
    }

    @Test
    void onlyAStoppedConsumerFailsLiveness() {
        expect(false, false, UP, DOWN); // Broker not reached yet.
        expect(true, true, UP, UP);
        expect(false, true, UP, DOWN);  // Broker connection lost.
        expect(true, true, UP, UP);
        expect(true, false, DOWN, DOWN);
    }

    @Test
    void stopBeforeTheFirstProbeIsDetected() {
        when(connector.getLiveness()).thenReturn(report(true));
        consumer.messageReceived();
        expect(true, false, DOWN, DOWN);
    }

    @Test
    void messagesWithoutAnAliveReportKeepLivenessHealthy() {
        when(connector.getLiveness()).thenReturn(report(false));
        consumer.messageReceived();
        expect(true, false, UP, UP);
    }

    @Test
    void disabledChannelKeepsLivenessHealthy() {
        when(connector.getLiveness()).thenReturn(HealthReport.OK_INSTANCE);
        assertEquals(UP, consumer.call().getStatus());
    }
}
