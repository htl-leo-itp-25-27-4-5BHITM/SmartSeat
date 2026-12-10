package at.htl.repository.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record AverageOccupancyDTO(
        LocalDate firstDate,
        LocalDate lastDate,
        String timeZone,
        Instant asOf,
        Instant nextDay,
        List<Seat> seats) {

    public record Seat(long id, String name, Double[] averageSeconds) {}
}
