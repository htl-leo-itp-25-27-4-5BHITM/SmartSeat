package at.htl.repository;

import io.smallrye.reactive.messaging.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttQoS;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SensorServiceTest {
    private final SensorService service = new SensorService();
    private final SeatRepository repository = mock(SeatRepository.class);

    private void deliver(String json, boolean retained) {
        service.seatRepository = repository;
        var message = spy(MqttMessage.of("pico-data", json.getBytes(StandardCharsets.UTF_8),
                MqttQoS.AT_LEAST_ONCE, retained));
        service.handleIncoming(message).toCompletableFuture().join();
        verify(message).ack();
    }

    @Test
    void acceptsNumericAndStringIds() {
        when(repository.updateSeatFromSensor(1L)).thenReturn(true);
        deliver("{\"id\":1,\"motion\":true}", false);
        deliver("{\"id\":\"1\",\"motion\":true}", false);
        verify(repository, times(2)).updateSeatFromSensor(1L);
    }

    @Test
    void rejectsInvalidInputAndContinues() {
        for (String json : new String[]{"{", "null", "[]", "{}", "{\"id\":1}",
                "{\"id\":1,\"motion\":null}", "{\"id\":1,\"motion\":false}",
                "{\"id\":1,\"motion\":\"true\"}", "{\"id\":1,\"status\":false}",
                "{\"id\":1,\"motion\":true,\"status\":false}",
                "{\"id\":1,\"motion\":true} {}", "{\"motion\":true}"}) deliver(json, false);
        for (String id : new String[]{"null", "0", "-1", "1.5", "true", "\"\"",
                "\" 1\"", "\"1.0\"", "9223372036854775808", "\"9223372036854775808\""}) {
            deliver("{\"id\":" + id + ",\"motion\":true}", false);
        }
        deliver("{\"id\":1,\"motion\":true}", true);
        verifyNoInteractions(repository);
        deliver("{\"id\":1,\"motion\":true}", false);
        verify(repository).updateSeatFromSensor(1L);
    }

    @Test
    void unknownSeatDoesNotCreateState() {
        SeatRepository actual = new SeatRepository();
        actual.em = mock(jakarta.persistence.EntityManager.class);
        assertFalse(actual.updateSeatFromSensor(999L));
        verify(actual.em).find(at.htl.model.Seat.class, 999L);
        verifyNoMoreInteractions(actual.em);
    }
}
