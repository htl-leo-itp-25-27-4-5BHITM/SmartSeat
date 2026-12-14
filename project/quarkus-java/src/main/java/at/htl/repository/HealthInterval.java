package at.htl.repository;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "sensor_health_history", indexes = {
        @Index(columnList = "seat_id,started_at"), @Index(columnList = "ended_at")})
class HealthInterval {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(name = "seat_id", nullable = false)
    long seatId;
    @Column(nullable = false, length = 16)
    String state;
    @Column(name = "started_at", nullable = false)
    Instant start;
    @Column(name = "ended_at")
    Instant end;

    protected HealthInterval() {}

    HealthInterval(long seatId, SensorHealthState state, Instant start) {
        this.seatId = seatId;
        this.state = state.name();
        this.start = start;
    }
}
