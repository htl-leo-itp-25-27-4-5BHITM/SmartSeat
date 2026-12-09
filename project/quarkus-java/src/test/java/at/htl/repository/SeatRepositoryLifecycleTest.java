package at.htl.repository;

import at.htl.model.Duration;
import at.htl.model.History;
import at.htl.model.Seat;

import at.htl.sockets.SeatWebSocket;
import jakarta.enterprise.event.Event;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SeatRepositoryLifecycleTest {

    @Test
    void motionAcceptedAtThePersistedDeadlineStartsAnotherInterval() {
        EntityManager em = mock(EntityManager.class);
        Seat seat = new Seat("Test seat", false);
        seat.setOccupiedSince(Instant.parse("2026-01-03T22:59:35Z"));
        seat.setLastAcceptedOccupancy(Instant.parse("2026-01-03T22:59:50Z"));
        when(em.find(Seat.class, 1L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(seat);
        when(em.find(Duration.class, 1)).thenReturn(new Duration(35));

        SeatRepository restarted = new SeatRepository();
        restarted.em = em;
        restarted.clock = Clock.fixed(Instant.parse("2026-01-04T00:00:24+01:00"), ZoneId.of("Europe/Vienna"));
        restarted.updateSeatFromSensor(1L);
        assertEquals(Instant.parse("2026-01-03T22:59:35Z"), seat.getOccupiedSince());
        assertEquals(restarted.clock.instant(), seat.getLastAcceptedOccupancy());
        verify(em, never()).persist(any());

        Instant refreshedDeadline = restarted.clock.instant().plusSeconds(35);
        restarted.clock = Clock.fixed(refreshedDeadline, restarted.clock.getZone());
        restarted.updateSeatFromSensor(1L);
        restarted.updateSeatFromSensor(1L);
        assertEquals(refreshedDeadline, seat.getOccupiedSince());
        assertEquals(refreshedDeadline, seat.getLastAcceptedOccupancy());
        ArgumentCaptor<History> history = ArgumentCaptor.forClass(History.class);
        verify(em, times(1)).persist(history.capture());
        assertEquals(LocalDateTime.parse("2026-01-04T00:00:59"), history.getValue().getEndedAt());
        assertEquals(84, history.getValue().getTimePassed());
    }

    @Test
    @SuppressWarnings("unchecked")
    void preservesStartOnRepeatedObservationAndReleasesAcrossDstBoundary() {
        EntityManager entityManager = mock(EntityManager.class);
        SeatWebSocket webSocket = mock(SeatWebSocket.class);
        Clock clock = mock(Clock.class);
        SeatRepository repository = new SeatRepository();
        repository.em = entityManager;
        repository.ws = webSocket;
        repository.clock = clock;
        repository.seatChanges = mock(Event.class);
        doAnswer(invocation -> {
            repository.publishCommittedChange(invocation.getArgument(0));
            return null;
        }).when(repository.seatChanges).fire(any());

        Seat seat = new Seat("Testplatz", true);
        seat.setId(42L);
        Duration timeout = new Duration(35);
        Instant firstObservation = Instant.parse("2026-10-25T00:59:50Z");
        Instant repeatedObservation = Instant.parse("2026-10-25T01:00:20Z");
        Instant release = Instant.parse("2026-10-25T01:00:56Z");

        when(entityManager.find(Seat.class, 42L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(seat);
        TypedQuery<Long> candidates = mock(TypedQuery.class);
        when(entityManager.createQuery(anyString(), eq(Long.class))).thenReturn(candidates);
        when(candidates.setParameter(eq("threshold"), any(Instant.class))).thenReturn(candidates);
        when(candidates.getResultList()).thenReturn(List.of(42L));
        when(entityManager.find(Duration.class, 1)).thenReturn(timeout);
        when(clock.instant()).thenReturn(firstObservation, repeatedObservation, repeatedObservation.plusSeconds(34), release, release);
        when(clock.getZone()).thenReturn(ZoneId.of("Europe/Vienna"));

        repository.updateSeatFromSensor(42L);
        assertFalse(seat.getStatus());
        assertEquals(firstObservation, seat.getOccupiedSince());

        repository.updateSeatFromSensor(42L);
        assertEquals(firstObservation, seat.getOccupiedSince(),
                "A repeated occupied observation must not restart the interval");

        repository.checkInactiveSeats();
        assertFalse(seat.getStatus(), "Refresh extends the inactivity deadline" );
        repository.checkInactiveSeats();
        repository.checkInactiveSeats();

        assertTrue(seat.getStatus());
        assertNull(seat.getOccupiedSince());
        ArgumentCaptor<History> history = ArgumentCaptor.forClass(History.class);
        verify(entityManager).persist(history.capture());
        assertEquals(65, history.getValue().getTimePassed(),
                "Elapsed time must remain continuous while Vienna leaves daylight-saving time");
        assertEquals(LocalDateTime.parse("2026-10-25T02:00:55"), history.getValue().getEndedAt());
        verify(webSocket).broadcastSeatUpdate();
    }
}
