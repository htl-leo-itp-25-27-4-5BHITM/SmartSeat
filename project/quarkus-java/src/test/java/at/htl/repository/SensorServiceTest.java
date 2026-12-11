package at.htl.repository;

import io.netty.handler.codec.mqtt.MqttQoS;
import io.smallrye.reactive.messaging.mqtt.MqttMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class SensorServiceTest {
    private final SensorService service = new SensorService();
    private final SeatRepository repository = mock(SeatRepository.class);
    private final SensorHealthService health = mock(SensorHealthService.class);
    private final SensorHealthConfig config = new SensorHealthConfig();

    @BeforeEach
    void setup() {
        config.acceptFlatMotion = true;
        service.seatRepository = repository;
        service.sensorHealthService = health;
        service.sensorHealthConfig = config;
    }

    private void deliver(String json, boolean retained) {
        var message = spy(MqttMessage.of("pico-data", json.getBytes(StandardCharsets.UTF_8),
                MqttQoS.AT_LEAST_ONCE, retained));
        service.handleIncoming(message).toCompletableFuture().join();
        verify(message).ack();
    }

    @Test
    void acceptsStrictEnvelopeIdsAndExactLegacyShape() {
        when(repository.updateSeatFromSensor(1L)).thenReturn(true);
        deliver("{\"messageType\":\"motion\",\"data\":{\"id\":1,\"motion\":true}}", false);
        deliver("{\"messageType\":\"motion\",\"data\":{\"id\":\"1\",\"motion\":true}}", false);
        deliver("{\"id\":\"1\",\"motion\":true}", false);
        verify(repository, times(3)).updateSeatFromSensor(1L);
        verify(health, times(2)).recordAccepted(1L, true);
        verify(health).recordAccepted(1L, false);
        verify(health, times(3)).publishCurrent();
    }

    @Test
    void heartbeatUpdatesHealthWithoutOccupancy() {
        when(repository.acceptHeartbeat(1L)).thenReturn(true);
        deliver("{\"messageType\":\"heartbeat\",\"data\":{\"id\":1}}", false);
        verify(repository).acceptHeartbeat(1L);
        verify(repository, never()).updateSeatFromSensor(anyLong());
        verify(health).recordAccepted(1L, true);
        verify(health).publishCurrent();
    }

    @Test
    void rejectsMalformedStrictAndLegacyContractsThenContinues() {
        String[] invalid = {"{", "null", "[]", "{}",
                "{\"messageType\":\"motion\"}",
                "{\"messageType\":\"motion\",\"data\":null}",
                "{\"messageType\":\"other\",\"data\":{\"id\":1}}",
                "{\"messageType\":\"motion\",\"data\":{\"id\":1,\"motion\":false}}",
                "{\"messageType\":\"motion\",\"data\":{\"id\":1,\"motion\":true,\"extra\":1}}",
                "{\"messageType\":\"heartbeat\",\"data\":{\"id\":1,\"motion\":true}}",
                "{\"messageType\":\"heartbeat\",\"data\":{}}",
                "{\"messageType\":\"heartbeat\",\"data\":{\"id\":1},\"extra\":1}",
                "{\"id\":1,\"motion\":true,\"extra\":1}",
                "{\"id\":1,\"status\":false}",
                "{\"messageType\":\"motion\",\"data\":{\"id\":1,\"status\":false}}",
                "{\"messageType\":\"motion\",\"data\":{\"id\":1,\"motion\":true}} {}"};
        for (String json : invalid) deliver(json, false);
        for (String id : new String[]{"null", "0", "-1", "1.5", "true", "\"\"", "\" 1\"", "\"1.0\"",
                "9223372036854775808", "\"9223372036854775808\""}) {
            deliver("{\"messageType\":\"heartbeat\",\"data\":{\"id\":" + id + "}}", false);
        }
        deliver("{\"messageType\":\"heartbeat\",\"data\":{\"id\":1}}", true);
        verifyNoInteractions(repository, health);

        when(repository.acceptHeartbeat(1L)).thenReturn(true);
        deliver("{\"messageType\":\"heartbeat\",\"data\":{\"id\":1}}", false);
        verify(health).recordAccepted(1L, true);
    }

    @Test
    void disabledCompatibilityRejectsFlatAndStatus() {
        config.acceptFlatMotion = false;
        deliver("{\"id\":1,\"motion\":true}", false);
        deliver("{\"id\":1,\"status\":false}", false);
        verifyNoInteractions(repository, health);
    }

    @Test
    void unknownSeatDoesNotCreateHealth() {
        deliver("{\"messageType\":\"heartbeat\",\"data\":{\"id\":999}}", false);
        verify(repository).acceptHeartbeat(999L);
        verifyNoInteractions(health);
    }

    @Test
    void processingFailureDoesNotPublishHealthOrACombinedSnapshot() {
        when(repository.updateSeatFromSensor(1L)).thenThrow(new IllegalStateException("database unavailable"));
        var message = spy(MqttMessage.of("pico-data",
                "{\"messageType\":\"motion\",\"data\":{\"id\":1,\"motion\":true}}"
                        .getBytes(StandardCharsets.UTF_8),
                MqttQoS.AT_LEAST_ONCE, false));

        assertThrows(IllegalStateException.class, () -> service.handleIncoming(message));

        verifyNoInteractions(health);
        verify(message, never()).ack();
    }
}
