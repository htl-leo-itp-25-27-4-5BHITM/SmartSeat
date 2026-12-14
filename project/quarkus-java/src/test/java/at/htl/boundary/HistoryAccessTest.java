package at.htl.boundary;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;
import java.time.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

@QuarkusTest
class HistoryAccessTest {
    @Inject AdminSessions sessions;
    @Inject Clock clock;

    @Test
    void requiresSessionAndSevenDayWindow() {
        String path = "/api/dashboard/sensor-history";
        LocalDate today = LocalDate.now(clock);
        given().get(path).then().statusCode(401);
        given().cookie(AdminSessions.COOKIE,"fake").get(path).then().statusCode(401);
        var token = sessions.issue("admin", false).getValue();
        for (String suffix : new String[]{"", "?date=bad", "?date="+today.minusDays(7), "?date="+today.plusDays(1)}) {
            given().cookie(AdminSessions.COOKIE,token).get(path+suffix).then().statusCode(400);
        }
        given().cookie(AdminSessions.COOKIE,token).queryParam("date",today.minusDays(6).toString())
                .get(path).then().statusCode(200).header("Cache-Control",allOf(containsString("private"), containsString("no-store")))
                .body("zone",equalTo("Europe/Vienna")).body("seats[0].intervals[0].state",equalTo("UNKNOWN"));
    }
}
