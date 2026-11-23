package at.htl.model;

import com.fasterxml.jackson.databind.JsonNode;

/** Validated wire observation; storage continues to use false for occupied. */
public record SensorMessage(long id, boolean motion) {
    public static SensorMessage parse(JsonNode value) {
        if (value == null || !value.isObject() || value.has("status")
                || !value.path("motion").isBoolean() || !value.path("motion").booleanValue()) {
            throw new IllegalArgumentException("Invalid motion contract");
        }
        JsonNode id = value.path("id");
        long seatId;
        if (id.isIntegralNumber() && id.canConvertToLong()) {
            seatId = id.longValue();
        } else if (id.isTextual() && id.textValue().matches("[0-9]+")) {
            seatId = Long.parseLong(id.textValue());
        } else {
            throw new IllegalArgumentException("Invalid seat identifier");
        }
        if (seatId <= 0) throw new IllegalArgumentException("Invalid seat identifier");
        return new SensorMessage(seatId, true);
    }
}
