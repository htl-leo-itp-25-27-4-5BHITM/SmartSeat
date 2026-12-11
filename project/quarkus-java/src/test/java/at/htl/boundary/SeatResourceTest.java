package at.htl.boundary;

import at.htl.model.Seat;
import at.htl.model.User;
import at.htl.repository.SeatRepository;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.TimeZone;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static io.restassured.RestAssured.when;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
class SeatResourceTest {

    @Inject EntityManager em;
    @Inject PasswordHelper passwordHelper;
    @Inject SeatRepository seatRepository;

    @Test
    void explicitCorrectionRequiresAnAccountAndKeepsIncompleteTimingOutOfHistory() {
        String fixturePassword = UUID.randomUUID().toString();
        Instant legacyStart = Instant.parse("2026-01-03T22:59:50Z");
        QuarkusTransaction.requiringNew().run(() -> {
            Seat seat = em.find(Seat.class, 1L);
            seat.setStatus(false);
            seat.setOccupiedSince(legacyStart);
            seat.setLastAcceptedOccupancy(null);
            em.persist(new User("correction-fixture", passwordHelper.hashPassword(fixturePassword)));
        });
        String historicalCount = "select count(h) from History h where h.seat.id = 1";
        long before = QuarkusTransaction.requiringNew().call(() ->
                em.createQuery(historicalCount, Long.class).getSingleResult());
        try {
            given().contentType("application/json").body("{\"state\":\"FREE\"}")
                    .when().post("/api/seat/1/occupancy").then().statusCode(401);
            when().get("/api/seat/getAllSeats").then().statusCode(200)
                    .body("find { it.id == 1 }.state", is("UNKNOWN"));
            given().contentType("application/json")
                    .body(new SeatResource.OccupancyCorrection("FREE", "correction-fixture", fixturePassword))
                    .when().post("/api/seat/1/occupancy").then().statusCode(204);
            when().get("/api/seat/getAllSeats").then().statusCode(200)
                    .body("find { it.id == 1 }.state", is("FREE"));
            QuarkusTransaction.requiringNew().run(() -> {
                assertEquals(before, em.createQuery(historicalCount, Long.class).getSingleResult());
                assertEquals(legacyStart, em.createQuery(
                        "select i.occupiedSince from IncompleteOccupancy i where i.seat.id = 1", Instant.class)
                        .getSingleResult());
            });
        } finally {
            QuarkusTransaction.requiringNew().run(() -> {
                em.createQuery("delete from IncompleteOccupancy i where i.seat.id = 1").executeUpdate();
                em.createQuery("delete from User u where u.username = 'correction-fixture'").executeUpdate();
                Seat seat = em.find(Seat.class, 1L);
                seat.setStatus(true);
                seat.setOccupiedSince(null);
                seat.setLastAcceptedOccupancy(null);
            });
        }
    }

    @Test
    void getAllSeats() {
        when()
                .get("/api/seat/getAllSeats")
                .then()
                .statusCode(200)
                .body("size()", is(5))
                .body("id", everyItem(notNullValue()))
                .body("name", hasItems("Koje 1", "Koje 5"))
                .body("find { it.name == 'Koje 1'}.floor", is("1OG"))
                .body("find { it.name == 'Koje 5'}.floor", is("2OG"))
                .body("mapX", everyItem(allOf(greaterThanOrEqualTo(0.0f), lessThanOrEqualTo(1.0f))))
                .body("mapY", everyItem(allOf(greaterThanOrEqualTo(0.0f), lessThanOrEqualTo(1.0f))))
                .body("find { it.id == 4 }.state", is("UNKNOWN"))
                .body("find { it.id == 4 }.status", is(false));
    }

    @Test
    void getConfiguredFloors() {
        when().get("/api/seat/getFloors")
                .then().statusCode(200)
                .body("$", contains("1OG", "2OG"));
    }

    @Test
    void occupiedSinceIsAnAbsoluteInstantIndependentOfJvmTimezone() {
        ensureSeatOneIsFree();

        given().redirects().follow(false)
                .when().get("/api/seat/changeStatus/1")
                .then().statusCode(307);

        String timestamp = when().get("/api/seat/getAllSeats")
                .then().statusCode(200)
                .extract().jsonPath().getString("find { it.id == 1 }.occupiedSince");

        assertTrue(timestamp.endsWith("Z") || timestamp.matches(".*[+-]\\d{2}:\\d{2}$"));
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Honolulu"));
            Instant honolulu = Instant.parse(timestamp);
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
            Instant tokyo = Instant.parse(timestamp);
            assertEquals(honolulu, tokyo);
        } finally {
            TimeZone.setDefault(original);
            given().redirects().follow(false)
                    .when().get("/api/seat/changeStatus/1")
                    .then().statusCode(307);
        }
    }

    @Test
    void renameSupportsNoOpUniqueDuplicateBlankAndUnknownRequests() {
        given().contentType("application/json")
                .body("{\"id\":1,\"name\":\"  Koje 1  \"}")
                .when().post("/api/dashboard/rename")
                .then().statusCode(200)
                .body("find { it.id == 1 }.name", is("Koje 1"));

        given().contentType("application/json")
                .body("{\"id\":1,\"name\":\"Fensterplatz\"}")
                .when().post("/api/dashboard/rename")
                .then().statusCode(200)
                .body("find { it.id == 1 }.name", is("Fensterplatz"));

        given().contentType("application/json")
                .body("{\"id\":1,\"name\":\"Koje 2\"}")
                .when().post("/api/dashboard/rename")
                .then().statusCode(409);

        given().contentType("application/json")
                .body("{\"id\":1,\"name\":\"   \"}")
                .when().post("/api/dashboard/rename")
                .then().statusCode(400);

        given().contentType("application/json")
                .body("{\"id\":999,\"name\":\"Unbekannt\"}")
                .when().post("/api/dashboard/rename")
                .then().statusCode(404);

        given().contentType("application/json")
                .body("{\"id\":1,\"name\":\"Koje 1\"}")
                .when().post("/api/dashboard/rename")
                .then().statusCode(200);
    }

    private void ensureSeatOneIsFree() {
        seatRepository.acceptHeartbeat(1L);
        boolean free = when().get("/api/seat/getAllSeats")
                .then().statusCode(200)
                .extract().jsonPath().getBoolean("find { it.id == 1 }.status");
        if (!free) {
            given().redirects().follow(false)
                    .when().get("/api/seat/changeStatus/1")
                    .then().statusCode(307);
        }

    }
}
