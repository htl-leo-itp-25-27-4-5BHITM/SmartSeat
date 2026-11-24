package at.htl.sockets;

import at.htl.repository.SeatRepository;
import at.htl.repository.SensorHealthService;
import at.htl.repository.SensorHealthState;
import at.htl.repository.dto.SeatInformationDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import io.quarkus.websockets.next.CloseReason;
import io.quarkus.websockets.next.WebSocketConnection;
import io.smallrye.mutiny.Uni;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SeatWebSocketTest {
    @Test
    void connectAndReconnectReceiveCompleteCombinedSeatArrays() throws Exception {
        SeatRepository seats = mock(SeatRepository.class);
        SensorHealthService health = mock(SensorHealthService.class);
        SeatWebSocket socket = new SeatWebSocket();
        socket.seatRepository = seats;
        socket.sensorHealthService = health;
        socket.mapper = new ObjectMapper().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        Instant occupiedSince = Instant.parse("2026-11-23T09:58:00Z");
        when(seats.getAllSeats()).thenReturn(List.of(
                new SeatInformationDTO(1, "Koje <Nord>", true, "FREE", "1OG", "Left", 0.1, 0.2, null),
                new SeatInformationDTO(2, "Koje 2", false, "OCCUPIED", "2OG", "Right", 0.3, 0.4, occupiedSince),
                new SeatInformationDTO(3, "Koje 3", true, "FREE", "2OG", "Left", null, null, null),
                new SeatInformationDTO(4, "Koje 4", true, "FREE", "3OG", "Right", 0.5, 0.6, null)));
        when(health.stateFor(1)).thenReturn(SensorHealthState.UNKNOWN);
        when(health.stateFor(2)).thenReturn(SensorHealthState.ONLINE);
        when(health.stateFor(3)).thenReturn(SensorHealthState.STALE);
        when(health.stateFor(4)).thenReturn(SensorHealthState.OFFLINE);
        when(health.lastSeenAt(2)).thenReturn(Instant.parse("2026-11-23T10:00:00Z"));
        when(health.lastSeenAt(3)).thenReturn(Instant.parse("2026-11-23T09:59:30Z"));
        when(health.lastSeenAt(4)).thenReturn(Instant.parse("2026-11-23T09:00:00Z"));

        WebSocketConnection connection = mock(WebSocketConnection.class);
        when(connection.sendText(anyString())).thenReturn(Uni.createFrom().voidItem());
        when(connection.id()).thenReturn("seat-test");
        socket.onOpen(connection);
        socket.onClose(connection, mock(CloseReason.class));
        socket.onOpen(connection);

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(connection, times(2)).sendText(json.capture());
        for (String payload : json.getAllValues()) {
            var root = socket.mapper.readTree(payload);
            assertTrue(root.isArray());
            assertEquals(4, root.size());
            var first = root.get(0);
            assertEquals(1, first.get("id").longValue());
            assertEquals("Koje <Nord>", first.get("name").textValue());
            assertTrue(first.get("status").booleanValue());
            assertEquals("FREE", first.get("state").textValue());
            assertEquals("1OG", first.get("floor").textValue());
            assertEquals("Left", first.get("wing").textValue());
            assertEquals(0.1, first.get("mapX").doubleValue());
            assertEquals(0.2, first.get("mapY").doubleValue());
            assertTrue(first.get("occupiedSince").isNull());
            assertEquals("UNKNOWN", first.get("sensorHealthState").textValue());
            assertTrue(first.get("sensorLastSeenAt").isNull());
            assertEquals(occupiedSince.toString(), root.get(1).get("occupiedSince").textValue());
            assertEquals(List.of("UNKNOWN", "ONLINE", "STALE", "OFFLINE"),
                    java.util.stream.StreamSupport.stream(root.spliterator(), false)
                            .map(item -> item.get("sensorHealthState").textValue()).toList());
        }
    }

    @Test
    void compatibilityModeIsGreenWithoutAHealthTimestamp() throws Exception {
        SeatRepository seats = mock(SeatRepository.class);
        SensorHealthService health = mock(SensorHealthService.class);
        SeatWebSocket socket = new SeatWebSocket();
        socket.seatRepository = seats;
        socket.sensorHealthService = health;
        socket.mapper = new ObjectMapper().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        when(seats.getAllSeats()).thenReturn(List.of(
                new SeatInformationDTO(1, "Koje 1", true, "FREE", "1OG", "Left", null, null, null)));
        when(health.stateFor(1)).thenReturn(SensorHealthState.ONLINE);

        WebSocketConnection connection = mock(WebSocketConnection.class);
        when(connection.sendText(anyString())).thenReturn(Uni.createFrom().voidItem());
        socket.onOpen(connection);

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(connection).sendText(json.capture());
        var seat = socket.mapper.readTree(json.getValue()).get(0);
        assertEquals("ONLINE", seat.get("sensorHealthState").textValue());
        assertTrue(seat.get("sensorLastSeenAt").isNull());
    }
}
