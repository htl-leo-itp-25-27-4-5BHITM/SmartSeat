package at.htl.repository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.BadRequestException;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

@ApplicationScoped
public class AvailabilityHistory {
    @Inject Clock clock;
    @Inject HealthRecorder recorder;
    @Inject SeatRepository seats;

    public record Segment(String state, Instant start, Instant end) {}
    public record Row(long id, String name, List<Segment> intervals, Double onlinePercent,
                      long offlineMillis, long unknownMillis) {}
    public record Day(LocalDate date, String zone, Instant start, Instant nextMidnight, Instant asOf,
                      List<Row> seats) {}

    public Day query(String date) {
        Instant now = clock.instant();
        ZoneId zone = clock.getZone();
        LocalDate today = now.atZone(zone).toLocalDate();
        LocalDate selected;
        try {
            selected = LocalDate.parse(date == null ? "" : date);
        } catch (DateTimeException e) {
            throw new BadRequestException();
        }
        if (selected.isAfter(today) || selected.isBefore(today.minusDays(6))) throw new BadRequestException();
        Instant start = selected.atStartOfDay(zone).toInstant();
        Instant next = selected.plusDays(1).atStartOfDay(zone).toInstant();
        Instant until = now.isBefore(next) ? now : next;
        var grouped = recorder.read(start, until).stream().collect(Collectors.groupingBy(i -> i.seatId));
        return new Day(selected, zone.getId(), start, next, now, seats.getAllSeats().stream()
                .map(s -> row(s.id(), s.name(), grouped.getOrDefault(s.id(), List.of()), start, until)).toList());
    }

    static Row row(long id, String name, List<HealthInterval> intervals, Instant start, Instant until) {
        List<Segment> result = new ArrayList<>();
        Instant cursor = start;
        long online = 0, offline = 0, known = 0;
        for (var item : intervals) {
            Instant from = item.start.isBefore(cursor) ? cursor : item.start;
            Instant to = item.end == null || item.end.isAfter(until) ? until : item.end;
            if (!to.isAfter(from)) continue;
            if (from.isAfter(cursor)) result.add(new Segment("UNKNOWN", cursor, from));
            result.add(new Segment(item.state, from, to));
            long nanos = Duration.between(from, to).toNanos();
            known += nanos;
            if ("ONLINE".equals(item.state)) online += nanos;
            if ("OFFLINE".equals(item.state)) offline += nanos;
            cursor = to;
        }
        if (until.isAfter(cursor)) result.add(new Segment("UNKNOWN", cursor, until));
        return new Row(id, name, result, known == 0 ? null : 100.0 * online / known,
                offline / 1_000_000, (Duration.between(start, until).toNanos() - known) / 1_000_000);
    }
}
