package at.htl.smartseat.simulator;

import java.nio.charset.StandardCharsets;

public final class PayloadFormatter {
    private final String seatId;
    private final SimulatorMode mode;

    public PayloadFormatter(String seatId, SimulatorMode mode) {
        if (seatId == null || !seatId.matches("[1-9][0-9]*")) {
            throw new IllegalArgumentException("seat id must be a positive integer string");
        }
        this.seatId = seatId;
        this.mode = mode;
    }

    public PublicationRequest create(MessageKind kind, PublicationPurpose purpose) {
        if (mode == SimulatorMode.LEGACY && kind != MessageKind.MOTION) {
            throw new IllegalArgumentException("legacy mode has no heartbeat publication");
        }
        String json;
        if (mode == SimulatorMode.LEGACY) {
            json = "{\"id\":\"" + seatId + "\",\"motion\":true}";
        } else if (kind == MessageKind.MOTION) {
            json = "{\"messageType\":\"motion\",\"data\":{\"id\":\"" + seatId + "\",\"motion\":true}}";
        } else {
            json = "{\"messageType\":\"heartbeat\",\"data\":{\"id\":\"" + seatId + "\"}}";
        }
        return new PublicationRequest(kind, purpose, json.getBytes(StandardCharsets.UTF_8));
    }
}
