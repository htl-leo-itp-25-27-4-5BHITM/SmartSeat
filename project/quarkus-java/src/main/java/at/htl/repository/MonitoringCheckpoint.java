package at.htl.repository;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "sensor_checkpoint")
class MonitoringCheckpoint {
    @Id
    long id = 1;
    @Column(name = "confirmed_at", nullable = false)
    Instant confirmed;
}
