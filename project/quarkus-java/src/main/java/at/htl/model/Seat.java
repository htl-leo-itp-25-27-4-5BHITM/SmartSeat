package at.htl.model;
import jakarta.persistence.*;
import org.hibernate.annotations.ColumnDefault;

import java.time.Instant;

@Entity
public class Seat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    private SeatLocation location;

    private String name;

    @Column(name = "unoccupied")
    private Boolean status;

    @Column(name = "free_state_confirmed", nullable = false)
    @ColumnDefault("false")
    private boolean freeStateConfirmed;

    private Instant occupiedSince;
    private Instant lastAcceptedOccupancy;

    private Double mapX;

    private Double mapY;

    public Seat ( String name, boolean status) {
        setStatus(status);
        setName(name);
    }
    public Seat () {
    }

    //<editor-fold desc="Getter Setter">
    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }


    public boolean getStatus() {
        return Boolean.TRUE.equals(status) && freeStateConfirmed;
    }

    public void setStatus(boolean status) {
        this.status = status;
        this.freeStateConfirmed = status;
    }


    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public SeatLocation getLocation() {
        return location;
    }

    public void setLocation(SeatLocation location) {
        this.location = location;
    }

    public Instant getOccupiedSince() {
        return occupiedSince;
    }

    public void setOccupiedSince(Instant occupiedSince) {
        this.occupiedSince = occupiedSince;
    }

    public Instant getLastAcceptedOccupancy() {
        return lastAcceptedOccupancy;
    }

    public void setLastAcceptedOccupancy(Instant lastAcceptedOccupancy) {
        this.lastAcceptedOccupancy = lastAcceptedOccupancy;
    }

    public boolean hasTrustedOccupancy() {
        return Boolean.FALSE.equals(status) && occupiedSince != null && lastAcceptedOccupancy != null
                && !lastAcceptedOccupancy.isBefore(occupiedSince);
    }

    public boolean isAwaitingFirstReport() {
        return !freeStateConfirmed && !Boolean.FALSE.equals(status)
                && occupiedSince == null && lastAcceptedOccupancy == null;
    }

    public String occupancyState() {
        if (getStatus()) {
            return "FREE";
        }
        return hasTrustedOccupancy() ? "OCCUPIED" : "UNKNOWN";
    }

    public Double getMapX() {
        return mapX;
    }

    public void setMapX(Double mapX) {
        this.mapX = mapX;
    }

    public Double getMapY() {
        return mapY;
    }

    public void setMapY(Double mapY) {
        this.mapY = mapY;
    }

    //</editor-fold>
}
