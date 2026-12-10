package at.htl.repository;

import at.htl.model.Duration;
import at.htl.model.History;
import at.htl.model.Seat;
import at.htl.repository.dto.LiveOccupancyDTO;
import at.htl.sockets.SeatWebSocket;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

import static io.restassured.RestAssured.given;
import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@QuarkusTest
class LiveOccupancyTransactionTest {
    private static final String AVERAGE_PATH = "/api/dashboard/history/occupancy/average";
    @Inject SeatRepository repository;
    @Inject HistoryRepository history;
    @Inject EntityManager em;
    @Inject Clock clock;
    @InjectMock SeatWebSocket webSocket;

    @Test
    void timeoutPublishesOnlyAfterCommitAndCanRetryAfterRollback() {
        long seatId = addSeat();
        int originalTimeout = repository.getDuration();
        try {
            repository.changeDuration(0);
            startOccupancy(seatId);
            QuarkusTransaction.begin();
            try {
                repository.checkInactiveSeats();
                em.flush();
                var concurrentRead = CompletableFuture.supplyAsync(() ->
                        QuarkusTransaction.requiringNew().call(() -> liveSeat(seatId))).join();
                assertNotNull(concurrentRead.occupiedSince());
                assertEquals(0, completedSeconds(concurrentRead));
                verifyNoInteractions(webSocket);
            } finally {
                QuarkusTransaction.rollback();
            }

            assertNotNull(liveSeat(seatId).occupiedSince());
            verifyNoInteractions(webSocket);
            assertReleasePublishesSavedHistory(seatId);
            repository.checkInactiveSeats();
            repository.checkInactiveSeats();
            verify(webSocket).broadcastSeatUpdate();
        } finally {
            repository.changeDuration(originalTimeout);
            removeSeat(seatId);
        }
    }

    @Test
    void manualReleasePublishesOnlyAfterCommit() {
        long seatId = addSeat();
        try {
            startOccupancy(seatId);
            QuarkusTransaction.begin();
            try {
                assertTrue(repository.changeStatus(seatId));
                verifyNoInteractions(webSocket);
            } finally {
                QuarkusTransaction.rollback();
            }
            assertNotNull(liveSeat(seatId).occupiedSince());
            assertReleasePublishesSavedHistory(seatId);
            assertTrue(repository.changeStatus(seatId));
            verify(webSocket).broadcastSeatUpdate();
        } finally {
            removeSeat(seatId);
        }
    }

    @Test
    void liveEndpointReturnsActiveSeatsWithNoCompletedHistory() {
        long seatId = addSeat();
        try {
            startOccupancy(seatId);
            when().get("/api/dashboard/history/occupancy/live").then()
                    .statusCode(200)
                    .header("Cache-Control", is("no-store"))
                    .body("timeZone", is(clock.getZone().getId()))
                    .body("seats.find { it.id == " + seatId + " }.completedSeconds.sum()", is(0));
            when().get("/api/dashboard/history/occupancy/1900-01-01").then()
                    .statusCode(200)
                    .body("$", empty());
        } finally {
            removeSeat(seatId);
        }
    }

    @Test
    void averageEndpointReturnsCatalogAndCompletedTimeClippedToLocalDates() {
        LocalDate today = LocalDate.now(clock);
        long seatId = addSeat();
        try {
            String averageSeconds = "seats.find { it.id == " + seatId + " }.averageSeconds";
            given().queryParam("days", 30).queryParam("daySet", "weekdays")
                    .get(AVERAGE_PATH).then().statusCode(200)
                    .body("firstDate", is(today.minusDays(30).toString()))
                    .body("lastDate", is(today.minusDays(1).toString()))
                    .body("timeZone", is(clock.getZone().getId()))
                    .body(averageSeconds + "[9]", is(0f));

            QuarkusTransaction.requiringNew().run(() -> {
                Seat seat = em.find(Seat.class, seatId);
                em.persist(new History(seat, 840, today.atTime(0, 7)));
                em.persist(new History(seat, 840, today.atTime(9, 7)));
            });
            given().queryParam("days", 14).queryParam("daySet", "all")
                    .get(AVERAGE_PATH).then().statusCode(200)
                    .header("Cache-Control", is("no-store"))
                    .body("firstDate", is(today.minusDays(14).toString()))
                    .body(averageSeconds + "[23]", is(30f))
                    .body(averageSeconds + "[0]", is(0f))
                    .body(averageSeconds + "[9]", is(0f));
        } finally {
            removeSeat(seatId);
        }
    }

    @Test
    void averageEndpointRejectsUnsupportedAndMissingParameters() {
        when().get(AVERAGE_PATH).then().statusCode(400);
        given().queryParam("days", 15).queryParam("daySet", "all").get(AVERAGE_PATH).then().statusCode(400);
        given().queryParam("days", 14).queryParam("daySet", "weekend").get(AVERAGE_PATH).then().statusCode(400);
    }

    private void assertReleasePublishesSavedHistory(long seatId) {
        doAnswer(invocation -> {
            var snapshot = liveSeat(seatId);
            assertNull(snapshot.occupiedSince());
            assertTrue(completedSeconds(snapshot) > 0);
            return null;
        }).when(webSocket).broadcastSeatUpdate();
    }

    private long addSeat() {
        return QuarkusTransaction.requiringNew().call(() -> {
            Seat seat = new Seat("Live test seat", true);
            em.persist(seat);
            return seat.getId();
        });
    }

    private void startOccupancy(long seatId) {
        assertTrue(repository.updateSeatFromSensor(seatId));
        QuarkusTransaction.requiringNew().run(() ->
                em.find(Seat.class, seatId).setOccupiedSince(clock.instant().minusSeconds(120)));
    }

    private void removeSeat(long seatId) {
        QuarkusTransaction.requiringNew().run(() -> {
            em.createQuery("delete from History h where h.seat.id = :id")
                    .setParameter("id", seatId).executeUpdate();
            em.remove(em.find(Seat.class, seatId));
        });
    }

    private LiveOccupancyDTO.Seat liveSeat(long id) {
        return history.getLiveOccupancy().seats().stream()
                .filter(seat -> seat.id() == id)
                .findFirst().orElseThrow();
    }

    private long completedSeconds(LiveOccupancyDTO.Seat seat) {
        return Arrays.stream(seat.completedSeconds()).sum();
    }
}
