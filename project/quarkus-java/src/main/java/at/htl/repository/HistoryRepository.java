package at.htl.repository;

import at.htl.model.History;
import at.htl.model.Seat;
import at.htl.repository.dto.HistoryDTO;
import at.htl.repository.dto.LiveOccupancyDTO;
import at.htl.repository.dto.SeatOccupancyDTO;
import at.htl.sockets.SeatWebSocket;
import io.quarkus.runtime.LaunchMode;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

@ApplicationScoped
public class HistoryRepository {

    private static final Random RANDOM = new Random();

    @Inject
    EntityManager em;

    @Inject
    SeatWebSocket ws;

    @Inject
    Clock clock;

    public long addHistories(HistoryDTO data) {
        if (LaunchMode.current() == LaunchMode.NORMAL) {
            return 403;
        }
        if (data == null) {
            return 400;
        }

        if (data.minSeconds() >= data.maxSeconds()) {
            return 400;
        }

        Seat seat = em.find(Seat.class, data.seat_id());

        if (seat == null) {
            return 404;
        }

        try {
                History history = new History();
                history.setSeat(seat);
                history.setEndedAt(data.dateTime());
                history.setTimePassed(
                        RANDOM.nextLong(
                                data.minSeconds(),
                                data.maxSeconds()
                        )
                );

                em.persist(history);
            ws.broadcastSeatUpdate();
            return 200;

        } catch (Exception e) {
            e.printStackTrace();
            return 500;
        }
    }

    public List<SeatOccupancyDTO> getOccupancyForDate(LocalDate date) {

        LocalDateTime startDay = date.atStartOfDay();
        List<Seat> seats = em.createQuery("select s from Seat s order by s.id", Seat.class)
                .getResultList();

        List<History> histories = em.createQuery("""
            select h
            from History h
            join fetch h.seat
            where h.endedAt > :start
            """, History.class)
                .setParameter("start", startDay)
                .getResultList();

        return calculateOccupancy(seats, histories, date);
    }

    public LiveOccupancyDTO getLiveOccupancy() {
        Instant asOf = clock.instant();
        ZoneId zone = clock.getZone();
        LocalDate date = asOf.atZone(zone).toLocalDate();
        LocalDateTime startDay = date.atStartOfDay();
        LocalDateTime endDay = date.plusDays(1).atStartOfDay();
        Instant nextDay = date.plusDays(1).atStartOfDay(zone).toInstant();

        // One statement sees either the active interval or the committed history after a release.
        List<Tuple> rows = em.createQuery("""
                select s.id, s.name,
                       case when s.status = false and s.lastAcceptedOccupancy >= s.occupiedSince
                            then s.occupiedSince else null end,
                       h.endedAt, h.timePassed
                from Seat s
                left join History h on h.seat = s and h.endedAt > :start
                order by s.id
                """, Tuple.class)
                .setParameter("start", startDay)
                .getResultList();

        Map<Long, LiveOccupancyDTO.Seat> seats = new LinkedHashMap<>();
        for (Tuple row : rows) {
            long id = row.get(0, Long.class);
            var seat = seats.computeIfAbsent(id, ignored -> new LiveOccupancyDTO.Seat(
                    id, row.get(1, String.class),
                    row.get(2, Instant.class),
                    new long[24]));
            LocalDateTime endedAt = row.get(3, LocalDateTime.class);
            if (endedAt != null) {
                addCompletedInterval(seat.completedSeconds(), endedAt, row.get(4, Long.class), startDay, endDay);
            }
        }

        return new LiveOccupancyDTO(
                date, zone.getId(), asOf, nextDay, hourRanges(date, zone, nextDay), List.copyOf(seats.values()));
    }

    private static List<LiveOccupancyDTO.HourRange> hourRanges(LocalDate date, ZoneId zone, Instant nextDay) {
        List<LiveOccupancyDTO.HourRange> ranges = new ArrayList<>();
        Instant start = date.atStartOfDay(zone).toInstant();
        while (start.isBefore(nextDay)) {
            var local = start.atZone(zone);
            Instant end = local.toLocalDateTime().truncatedTo(ChronoUnit.HOURS)
                    .plusHours(1).toInstant(local.getOffset());
            var transition = zone.getRules().nextTransition(start);
            if (transition != null && transition.getInstant().isBefore(end)) {
                end = transition.getInstant();
            }
            if (nextDay.isBefore(end)) {
                end = nextDay;
            }
            ranges.add(new LiveOccupancyDTO.HourRange(local.getHour(), start, end));
            start = end;
        }
        return ranges;
    }

    private static boolean addCompletedInterval(
            long[] buckets, LocalDateTime end, long seconds, LocalDateTime startDay, LocalDateTime endDay) {
        LocalDateTime start = end.minusSeconds(Math.max(0, seconds));
        LocalDateTime current = start.isBefore(startDay) ? startDay : start;
        LocalDateTime effectiveEnd = end.isAfter(endDay) ? endDay : end;
        boolean hasData = false;
        while (current.isBefore(effectiveEnd)) {
            int hour = current.getHour();
            LocalDateTime nextHour = current.truncatedTo(ChronoUnit.HOURS).plusHours(1);
            LocalDateTime border = nextHour.isBefore(effectiveEnd) ? nextHour : effectiveEnd;
            long overlap = Duration.between(current, border).toSeconds();
            if (overlap > 0) {
                buckets[hour] = Math.min(3600, buckets[hour] + overlap);
                hasData = true;
            }
            current = border;
        }
        return hasData;
    }

    static List<SeatOccupancyDTO> calculateOccupancy(
            List<Seat> seats, List<History> histories, LocalDate date) {
        LocalDateTime startDay = date.atStartOfDay();
        LocalDateTime endDay = date.plusDays(1).atStartOfDay();
        Map<Long, long[]> occupancySeconds = new LinkedHashMap<>();
        seats.forEach(seat -> occupancySeconds.put(seat.getId(), new long[24]));
        boolean hasData = false;

        for (History history : histories) {
            long[] buckets = occupancySeconds.get(history.getSeat().getId());
            if (buckets != null && addCompletedInterval(
                    buckets, history.getEndedAt(), history.getTimePassed(), startDay, endDay)) {
                hasData = true;
            }
        }

        if (!hasData) {
            return List.of();
        }

        List<SeatOccupancyDTO> result = new ArrayList<>();
        for (Seat seat : seats) {
            long[] buckets = occupancySeconds.get(seat.getId());

            for (int hour = 0; hour < 24; hour++) {

                result.add(
                        new SeatOccupancyDTO(
                                seat.getId(),
                                seat.getName(),
                                String.format("%02d:00", hour),
                                Math.round(
                                        ((double) buckets[hour] / 3600.0) * 100
                                ) / 100.0
                        )
                );
            }
        }

        return result;
    }
}
