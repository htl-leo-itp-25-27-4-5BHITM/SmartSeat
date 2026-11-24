package at.htl.repository.dto;

import at.htl.repository.SensorHealthState;

import java.time.Instant;

public record SeatSnapshotDTO(
        long id,
        String name,
        boolean status,
        String state,
        String floor,
        String wing,
        Double mapX,
        Double mapY,
        Instant occupiedSince,
        SensorHealthState sensorHealthState,
        Instant sensorLastSeenAt
) {
    public static SeatSnapshotDTO from(
            SeatInformationDTO seat,
            SensorHealthState sensorHealthState,
            Instant sensorLastSeenAt
    ) {
        return new SeatSnapshotDTO(
                seat.id(), seat.name(), seat.status(), seat.state(), seat.floor(), seat.wing(),
                seat.mapX(), seat.mapY(), seat.occupiedSince(), sensorHealthState, sensorLastSeenAt
        );
    }
}
