package at.htl.repository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.List;

@ApplicationScoped
@Transactional(Transactional.TxType.REQUIRES_NEW)
public class HealthStore {
    @Inject EntityManager em;

    void recover(Instant now, Instant cutoff) {
        MonitoringCheckpoint checkpoint = em.find(MonitoringCheckpoint.class, 1L);
        if (checkpoint == null) checkpoint = new MonitoringCheckpoint();
        Instant confirmed = checkpoint.confirmed;
        for (HealthInterval row : em.createQuery("from HealthInterval where end is null", HealthInterval.class).getResultList()) {
            row.end = confirmed == null || confirmed.isBefore(row.start) ? row.start : confirmed;
        }
        checkpoint.confirmed = now;
        em.merge(checkpoint);
        prune(cutoff);
    }

    void cleanup(Instant cutoff) { prune(cutoff); }

    private void prune(Instant cutoff) {
        em.createQuery("delete from HealthInterval h where h.end <= :cutoff")
                .setParameter("cutoff", cutoff).executeUpdate();
        em.createQuery("update HealthInterval h set h.start = :cutoff where h.start < :cutoff")
                .setParameter("cutoff", cutoff).executeUpdate();
    }

    void save(List<HealthInterval> changes, Instant checkpoint) {
        for (HealthInterval row : changes) {
            em.createQuery("update HealthInterval h set h.end = :time where h.seatId = :seat and h.end is null")
                    .setParameter("seat", row.seatId).setParameter("time", row.start).executeUpdate();
            em.persist(row);
        }
        if (checkpoint != null) em.find(MonitoringCheckpoint.class, 1L).confirmed = checkpoint;
    }

    List<HealthInterval> between(Instant start, Instant end) {
        return em.createQuery("""
                from HealthInterval h where h.start < :end and (h.end is null or h.end > :start)
                order by h.seatId, h.start, h.id
                """, HealthInterval.class).setParameter("start", start).setParameter("end", end).getResultList();
    }
}
