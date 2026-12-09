package at.htl.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "incomplete_occupancy")
public class IncompleteOccupancy {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "seat_id")
    private Seat seat;

    @Column(name = "occupied_since")
    private Instant occupiedSince;

    @Column(name = "last_accepted_occupancy")
    private Instant lastAcceptedOccupancy;

    @Column(name = "resolved_at", nullable = false)
    private Instant resolvedAt;

    protected IncompleteOccupancy() {
    }

    public IncompleteOccupancy(Seat seat, Instant resolvedAt) {
        this.seat = seat;
        this.occupiedSince = seat.getOccupiedSince();
        this.lastAcceptedOccupancy = seat.getLastAcceptedOccupancy();
        this.resolvedAt = resolvedAt;
    }
}
