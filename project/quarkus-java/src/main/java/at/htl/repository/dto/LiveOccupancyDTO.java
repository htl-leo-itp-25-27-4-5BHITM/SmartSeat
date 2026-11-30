package at.htl.repository.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record LiveOccupancyDTO(
        LocalDate date,
        String timeZone,
        Instant asOf,
        Instant nextDay,
        List<HourRange> hourRanges,
        List<Seat> seats) {

    public record HourRange(int hour, Instant start, Instant end) {}

    public record Seat(long id, String name, Instant occupiedSince, long[] completedSeconds) {}
}
