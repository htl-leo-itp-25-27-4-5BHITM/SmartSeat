package at.htl.repository;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static at.htl.repository.SensorHealthState.*;

class AvailabilityHistoryTest {
    @Test
    void clipsAndExcludesGaps() {
        Instant start = Instant.EPOCH;
        var a = new HealthInterval(1, ONLINE, start.minusSeconds(30));
        a.end = start.plusSeconds(45 * 60);
        var b = new HealthInterval(1, STALE, a.end);
        b.end = b.start.plusSeconds(300);
        var c = new HealthInterval(1, OFFLINE, b.end.plusSeconds(900));
        var row = AvailabilityHistory.row(1, "A", List.of(a,b,c), start, start.plusSeconds(4500));
        assertEquals(75.0, row.onlinePercent());
        assertEquals(600000, row.offlineMillis());
        assertEquals(900000, row.unknownMillis());
        assertEquals("UNKNOWN", row.intervals().get(2).state());
        assertNull(AvailabilityHistory.row(1, "B", List.of(), start, a.end).onlinePercent());
    }

    @Test
    void clockChanges() {
        var history = new AvailabilityHistory();
        history.recorder = mock(HealthRecorder.class);
        history.seats = mock(SeatRepository.class);
        Map.of("2026-03-29",23L,"2026-10-25",25L).forEach((date, hours) -> {
            history.clock = Clock.fixed(Instant.parse(date + "T12:00:00Z"), ZoneId.of("Europe/Vienna"));
            var day = history.query(date);
            assertEquals(hours, Duration.between(day.start(), day.nextMidnight()).toHours());
        });
    }
}
