package at.htl.boundary;

import jakarta.ws.rs.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AdminSessionsTest {
    @Test
    void enforcesIdentityAndExpiration() {
        var sessions = new AdminSessions();
        sessions.clock = Clock.systemUTC();
        sessions.admins = Optional.of(Set.of("admin"));
        var admin = sessions.issue("admin", true);
        assertTrue(admin.isSecure() && admin.isHttpOnly());
        sessions.requireAdmin(admin.getValue());
        assertThrows(ForbiddenException.class, () -> sessions.requireAdmin(sessions.issue("viewer", false).getValue()));
        sessions.clock = Clock.offset(sessions.clock, Duration.ofHours(9));
        assertThrows(NotAuthorizedException.class, () -> sessions.requireAdmin(admin.getValue()));
    }
}
