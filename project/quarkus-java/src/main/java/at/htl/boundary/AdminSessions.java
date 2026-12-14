package at.htl.boundary;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotAuthorizedException;
import jakarta.ws.rs.core.NewCookie;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@ApplicationScoped
public class AdminSessions {
    static final String COOKIE = "smartseat-session";
    private static final int TTL = 8 * 3600;
    private record Session(String username, Instant expires) {}
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    @Inject Clock clock;
    @ConfigProperty(name = "smartseat.admin-users")
    Optional<Set<String>> admins;
    @ConfigProperty(name = "smartseat.secure-cookie", defaultValue = "false")
    boolean forceSecure;

    NewCookie issue(String username, boolean secure) {
        Instant now = clock.instant();
        sessions.values().removeIf(session -> !session.expires.isAfter(now));
        String token = UUID.randomUUID().toString();
        sessions.put(token, new Session(username, now.plusSeconds(TTL)));
        return new NewCookie.Builder(COOKIE).value(token).path("/api/dashboard")
                .httpOnly(true).sameSite(NewCookie.SameSite.STRICT).secure(secure || forceSecure)
                .maxAge(TTL).build();
    }

    void requireAdmin(String token) {
        Session session = token == null ? null : sessions.get(token);
        if (session == null || !session.expires.isAfter(clock.instant())) {
            if (token != null) sessions.remove(token);
            throw new NotAuthorizedException("Session");
        }
        // Existing SmartSeat accounts are all dashboard administrators unless restricted.
        if (admins.isPresent() && !admins.get().contains(session.username)) throw new ForbiddenException();
    }
}
