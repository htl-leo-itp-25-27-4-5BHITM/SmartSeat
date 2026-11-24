package at.htl.model;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.HashSet;
import java.util.Set;

/** A fully validated sensor wire message. */
public record SensorMessage(long id, Kind kind, boolean legacy) {
    public enum Kind { MOTION, HEARTBEAT }

    public static SensorMessage parse(JsonNode root, boolean acceptFlatMotion) {
        requireObject(root);
        Set<String> fields = fields(root);

        if (fields.equals(Set.of("messageType", "data"))) {
            JsonNode type = root.get("messageType");
            JsonNode data = root.get("data");
            if (!type.isTextual()) throw invalid();
            requireObject(data);
            return switch (type.textValue()) {
                case "motion" -> parseMotion(data, false);
                case "heartbeat" -> parseHeartbeat(data);
                default -> throw invalid();
            };
        }

        if (fields.equals(Set.of("id", "motion"))) {
            if (!acceptFlatMotion) throw invalid();
            return parseMotion(root, true);
        }

        throw invalid();
    }

    private static SensorMessage parseMotion(JsonNode data, boolean legacy) {
        if (!fields(data).equals(Set.of("id", "motion"))
                || !data.get("motion").isBoolean()
                || !data.get("motion").booleanValue()) {
            throw invalid();
        }
        return new SensorMessage(parseId(data.get("id")), Kind.MOTION, legacy);
    }

    private static SensorMessage parseHeartbeat(JsonNode data) {
        if (!fields(data).equals(Set.of("id"))) throw invalid();
        return new SensorMessage(parseId(data.get("id")), Kind.HEARTBEAT, false);
    }

    private static long parseId(JsonNode id) {
        long value;
        try {
            if (id != null && id.isIntegralNumber() && id.canConvertToLong()) {
                value = id.longValue();
            } else if (id != null && id.isTextual() && id.textValue().matches("[1-9][0-9]*")) {
                value = Long.parseLong(id.textValue());
            } else {
                throw invalid();
            }
        } catch (NumberFormatException ignored) {
            throw invalid();
        }
        if (value <= 0) throw invalid();
        return value;
    }

    private static void requireObject(JsonNode node) {
        if (node == null || !node.isObject()) throw invalid();
    }

    private static Set<String> fields(JsonNode node) {
        Set<String> result = new HashSet<>();
        node.fieldNames().forEachRemaining(result::add);
        return result;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid sensor message contract");
    }
}
