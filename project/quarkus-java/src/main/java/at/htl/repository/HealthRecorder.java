package at.htl.repository;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.time.*;
import java.util.*;

import static at.htl.repository.SensorHealthState.*;

@ApplicationScoped
public class HealthRecorder {
    @Inject HealthStore store;
    @Inject SensorHealthConfig config;
    @Inject Clock clock;
    private static final Logger LOG = Logger.getLogger(HealthRecorder.class);
    private final Map<Long, SensorHealthState> recorded = new HashMap<>();
    private Instant checkpoint;
    private LocalDate cleaned;
    private Instant evidenceFrom;

    void start(@Observes StartupEvent event) {
        record(Map.of(), null, clock.instant());
    }

    // One writer orders message receipt, age transitions, checkpoints and retention.
    synchronized void record(Map<Long, SensorHealthService.RuntimeState> states, Long receipt, Instant now) {
        LocalDate today = now.atZone(clock.getZone()).toLocalDate();
        Instant cutoff = today.minusDays(6).atStartOfDay(clock.getZone()).toInstant();
        try {
            if (checkpoint == null) {
                store.recover(now, cutoff);
                checkpoint = now;
                cleaned = today;
                evidenceFrom = now;
                recorded.clear();
            } else if (!today.equals(cleaned)) {
                store.cleanup(cutoff);
                cleaned = today;
            }
            List<HealthInterval> changes = new ArrayList<>();
            for (var entry : states.entrySet()) {
                long id = entry.getKey();
                var state = entry.getValue();
                if (!state.envelopeSeen() || state.lastSeenAt().isBefore(evidenceFrom)) continue;
                Instant stale = state.lastSeenAt().plus(config.onlineThreshold());
                Instant offline = state.lastSeenAt().plus(config.offlineThreshold());
                if (recorded.get(id) == ONLINE && now.isAfter(stale)) change(changes, id, STALE, stale);
                if (recorded.get(id) == STALE && now.isAfter(offline)) change(changes, id, OFFLINE, offline);
            }
            if (receipt != null && recorded.get(receipt) != ONLINE) change(changes, receipt, ONLINE, now);
            boolean due = !now.isBefore(checkpoint.plusSeconds(10));
            if (!changes.isEmpty() || due) store.save(changes, due ? now : null);
            if (due) checkpoint = now;
        } catch (RuntimeException failure) {
            checkpoint = null;
            LOG.error("Sensor history interrupted, will recover at next evaluation", failure);
        }
    }

    private void change(List<HealthInterval> changes, long id, SensorHealthState state, Instant time) {
        recorded.put(id, state);
        changes.add(new HealthInterval(id, state, time));
    }

    synchronized List<HealthInterval> read(Instant start, Instant end) {
        if (checkpoint == null) throw new jakarta.ws.rs.ServiceUnavailableException();
        return store.between(start, end);
    }
}
