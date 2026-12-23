package at.htl.repository;

import io.netty.handler.codec.mqtt.MqttQoS;
import io.smallrye.reactive.messaging.mqtt.MqttMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SensorServiceTest {
    private final SensorService service = new SensorService();
    private final SeatRepository repository = mock(SeatRepository.class);
    private final SensorHealthService health = mock(SensorHealthService.class);
    private final SensorHealthConfig config = new SensorHealthConfig();
    private static final String MOTION = "{\"messageType\":\"motion\",\"data\":{\"id\":1,\"motion\":true}}";
    private static final Logger SENSOR_LOG = Logger.getLogger("at.htl.sensor");
    private final List<LogRecord> records = new ArrayList<>();
    private final Handler capture = new Handler() {
        @Override public void publish(LogRecord record) { records.add(record); }
        @Override public void flush() {}
        @Override public void close() {}
    };
    private long now;

    @BeforeEach
    void setup() {
        config.acceptFlatMotion = true;
        service.seatRepository = repository;
        service.sensorHealthService = health;
        service.sensorHealthConfig = config;
        service.consumer = mock(SensorConsumerHealth.class);
        service.nanoTime = () -> now;
        SENSOR_LOG.addHandler(capture);
    }

    @AfterEach
    void stopCapturing() {
        SENSOR_LOG.removeHandler(capture);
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
    void failedSeatUpdateIsConsumedWithoutHealthOrSnapshot() {
        when(repository.updateSeatFromSensor(1L))
                .thenThrow(new IllegalStateException("database unavailable"))
                .thenReturn(true);
        deliver(MOTION, false);
        verifyNoInteractions(health);

        deliver(MOTION, false);
        verify(health).recordAccepted(1L, true);
        verify(health).publishCurrent();
    }

    @Test
    void failedSnapshotKeepsLiveness() {
        when(repository.acceptHeartbeat(1L)).thenReturn(true);
        doThrow(new IllegalStateException("database unavailable")).doNothing().when(health).publishCurrent();
        deliver(heartbeat(1), false);
        verify(health).recordAccepted(1L, true);

        deliver(heartbeat(1), false);
        verify(health, times(2)).recordAccepted(1L, true);
        verify(health, times(2)).publishCurrent();
    }

    @Test
    void errorsStillStopTheConsumer() {
        when(repository.acceptHeartbeat(1L)).thenThrow(new OutOfMemoryError());
        assertThrows(OutOfMemoryError.class, () -> deliver(heartbeat(1), false));
    }

    @Test
    void slowFailureDiscardsWaitingMessagesForFiveSeconds() {
        when(repository.acceptHeartbeat(anyLong())).thenAnswer(call -> {
            now += SensorService.SLOW + 1;
            throw new IllegalStateException("timeout");
        });
        deliver(heartbeat(1), false);
        for (int i = 0; i < 200; i++) deliver(MOTION, false);
        now += SensorService.PAUSE_AFTER_FAILURE - 1;
        deliver(MOTION, false);
        verify(repository, never()).updateSeatFromSensor(anyLong());
        verifyNoInteractions(health);

        now += 1;
        when(repository.updateSeatFromSensor(1L)).thenReturn(true);
        deliver(MOTION, false);
        verify(health).recordAccepted(1L, true);
    }

    @Test
    void slowSuccessDiscardsWaitingMessagesForOneSecond() {
        when(repository.acceptHeartbeat(1L)).thenAnswer(call -> {
            now += SensorService.SLOW + 1;
            return true;
        });
        when(repository.updateSeatFromSensor(1L)).thenReturn(true);
        deliver(heartbeat(1), false);
        verify(health).recordAccepted(1L, true);
        deliver(MOTION, false);
        verify(repository, never()).updateSeatFromSensor(anyLong());

        now += SensorService.PAUSE_AFTER_SUCCESS;
        deliver(MOTION, false);
        verify(repository).updateSeatFromSensor(1L);
    }

    @Test
    void fastFailureOfOneSeatDoesNotAffectAnother() {
        when(repository.acceptHeartbeat(1L)).thenThrow(new IllegalStateException("seat fault"));
        when(repository.acceptHeartbeat(2L)).thenReturn(true);
        for (int i = 0; i < 3; i++) {
            deliver(heartbeat(1), false);
            deliver(heartbeat(2), false);
        }
        verify(health, times(3)).recordAccepted(2L, true);
        verify(health, never()).recordAccepted(eq(1L), anyBoolean());
        assertEquals(1, logged(Level.SEVERE).size());
    }

    @Test
    void seriesOfFailuresIsLoggedOnceWithoutDetails() {
        when(repository.acceptHeartbeat(7L))
                .thenThrow(new IllegalStateException("password=hunter2", new java.net.SocketTimeoutException("hunter2")))
                .thenThrow(new IllegalStateException("password=hunter2"))
                .thenReturn(true);
        for (int i = 0; i < 4; i++) deliver(heartbeat(7), false);

        assertEquals(List.of("Processing failed for HEARTBEAT message of seat 7: java.lang.IllegalStateException, "
                + "caused by java.net.SocketTimeoutException"), logged(Level.SEVERE));
        assertEquals(List.of("Processing recovered for seat 7"), logged(Level.INFO));
        assertTrue(records.stream().noneMatch(record -> record.getThrown() != null
                || text(record).contains("hunter2") || text(record).contains("messageType")));
    }

    private static String heartbeat(long seat) {
        return "{\"messageType\":\"heartbeat\",\"data\":{\"id\":" + seat + "}}";
    }

    private List<String> logged(Level level) {
        return records.stream().filter(record -> record.getLevel().intValue() == level.intValue())
                .map(SensorServiceTest::text).toList();
    }

    private static String text(LogRecord record) {
        return record instanceof org.jboss.logmanager.ExtLogRecord extended
                ? extended.getFormattedMessage() : record.getMessage();
    }
}
