package at.htl.repository;

import at.htl.model.History;
import at.htl.model.Seat;
import at.htl.repository.dto.SeatOccupancyDTO;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HistoryRepositoryTest {
    private static final ZoneId VIENNA = ZoneId.of("Europe/Vienna");


    @Test
    void sumsHourOverlapCapsUtilizationAndKeepsCatalogIdentifiers() {
        Seat first = seat(2L, "Fenster");
        Seat nonContiguous = seat(42L, "Ruhezone");
        LocalDate date = LocalDate.of(2026, 10, 2);

        List<SeatOccupancyDTO> result = HistoryRepository.calculateOccupancy(
                List.of(first, nonContiguous),
                List.of(
                        history(nonContiguous, "2026-10-02T10:15:00", 900),
                        history(nonContiguous, "2026-10-02T11:15:00", 2700),
                        history(nonContiguous, "2026-10-02T10:50:00", 3600)
                ),
                date
        );

        assertEquals(48, result.size());
        assertEquals(1.0, value(result, 42L, "10:00"));
        assertEquals(0.25, value(result, 42L, "11:00"));
        assertTrue(result.stream().anyMatch(value ->
                value.seatId() == 2L && value.seatName().equals("Fenster")));
        assertTrue(result.stream().anyMatch(value ->
                value.seatId() == 42L && value.seatName().equals("Ruhezone")));
    }

    @Test
    void returnsExplicitEmptyResultForDateWithoutOverlap() {
        Seat seat = seat(42L, "Ruhezone");
        List<SeatOccupancyDTO> result = HistoryRepository.calculateOccupancy(
                List.of(seat),
                List.of(history(seat, "2026-10-01T10:00:00", 60)),
                LocalDate.of(2026, 10, 2)
        );
        assertTrue(result.isEmpty());
    }

    @Test
    void averagesQuietDaysAndExcludesWeekendsFromBothTotalsAndSampleCounts() {
        Seat seat = seat(42L, "Ruhezone");
        List<History> histories = List.of(
                history(seat, "2026-10-06T09:30:00", 2700),
                history(seat, "2026-10-08T10:15:00", 1800),
                history(seat, "2026-10-10T10:00:00", 3600));
        LocalDate first = LocalDate.of(2026, 10, 5);

        var all = HistoryRepository.calculateAverageOccupancy(
                List.of(seat), histories, first, first.plusDays(14), VIENNA, false).getFirst();
        var weekdays = HistoryRepository.calculateAverageOccupancy(
                List.of(seat), histories, first, first.plusDays(14), VIENNA, true).getFirst();

        assertEquals(42L, all.id());
        assertEquals("Ruhezone", all.name());
        assertEquals(6300.0 / 14, all.averageSeconds()[9]);
        assertEquals(270.0, weekdays.averageSeconds()[9]);
        assertEquals(90.0, weekdays.averageSeconds()[10]);
        assertEquals(0.0, weekdays.averageSeconds()[11]);
    }

    @Test
    void clipsBothEdgesAndCapsEachDayBeforeAveraging() {
        Seat seat = seat(42L, "Ruhezone");
        LocalDate first = LocalDate.of(2026, 10, 5);
        var average = HistoryRepository.calculateAverageOccupancy(List.of(seat), List.of(
                history(seat, "2026-10-05T00:15:00", 1800),
                history(seat, "2026-10-05T10:00:00", 3600),
                history(seat, "2026-10-05T09:45:00", 1800),
                history(seat, "2026-10-19T00:15:00", 1800)),
                first, first.plusDays(14), VIENNA, false).getFirst().averageSeconds();

        assertEquals(900.0 / 14, average[0]);
        assertEquals(3600.0 / 14, average[9]);
        assertEquals(900.0 / 14, average[23]);
    }

    @Test
    void daylightSavingOmitsSkippedHourAndCountsRepeatedHourOnce() {
        Seat seat = seat(42L, "Ruhezone");
        LocalDate spring = LocalDate.of(2026, 3, 29);
        List<History> springHistory = List.of(
                history(seat, "2026-03-29T03:00:00", 3600),
                history(seat, "2026-03-30T03:00:00", 1800));
        assertNull(HistoryRepository.calculateAverageOccupancy(List.of(seat), springHistory,
                spring, spring.plusDays(1), VIENNA, false).getFirst().averageSeconds()[2]);
        assertEquals(1800.0, HistoryRepository.calculateAverageOccupancy(List.of(seat), springHistory,
                spring, spring.plusDays(2), VIENNA, false).getFirst().averageSeconds()[2]);

        LocalDate fall = LocalDate.of(2026, 10, 25);
        List<History> fallHistory = List.of(
                history(seat, "2026-10-25T03:00:00", 3600),
                history(seat, "2026-10-25T02:45:00", 1800));
        assertEquals(1800.0, HistoryRepository.calculateAverageOccupancy(List.of(seat), fallHistory,
                fall, fall.plusDays(2), VIENNA, false).getFirst().averageSeconds()[2]);
    }

    private static Seat seat(long id, String name) {
        Seat seat = new Seat(name, true);
        seat.setId(id);
        return seat;
    }

    private static History history(Seat seat, String endedAt, long seconds) {
        return new History(seat, seconds, LocalDateTime.parse(endedAt));
    }

    private static double value(List<SeatOccupancyDTO> values, long seatId, String hour) {
        return values.stream()
                .filter(value -> value.seatId() == seatId && value.hour().equals(hour))
                .findFirst()
                .orElseThrow()
                .occupancy();
    }
}
