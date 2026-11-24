package at.htl.smartseat.simulator;

import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

public final class ScenarioParser {
    public static final Duration MAXIMUM_RUNTIME = Duration.ofMinutes(10);

    public Scenario parse(String input, SimulatorConfig config) {
        List<Scenario.Step> steps = new ArrayList<>();
        Duration bound = Duration.ZERO;
        String[] lines = input.split("\\R", -1);
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index].strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            try {
                if (line.startsWith("wait ")) {
                    Duration duration = duration(line.substring(5).trim(), config);
                    bound = bound.plus(duration);
                    steps.add(new Scenario.WaitStep(duration));
                } else if (line.startsWith("await ")) {
                    String[] parts = line.substring(6).trim().split("\\s+");
                    if (parts.length != 2) throw new IllegalArgumentException("await requires a condition and timeout");
                    validateCondition(parts[0]);
                    Duration timeout = duration(parts[1], config);
                    bound = bound.plus(timeout);
                    steps.add(new Scenario.AwaitStep(parts[0], timeout));
                } else if (isCommand(line)) {
                    steps.add(new Scenario.CommandStep(line));
                } else {
                    throw new IllegalArgumentException("unsupported step");
                }
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("invalid scenario line " + (index + 1) + ": " + e.getMessage());
            }
            if (bound.compareTo(MAXIMUM_RUNTIME) > 0) {
                throw new IllegalArgumentException("scenario maximum runtime exceeds " + MAXIMUM_RUNTIME);
            }
        }
        if (steps.isEmpty()) throw new IllegalArgumentException("scenario has no steps");
        return new Scenario(List.copyOf(steps), bound);
    }

    private static Duration duration(String value, SimulatorConfig config) {
        Duration result = switch (value) {
            case "refresh" -> config.motionRefresh();
            case "liveness" -> config.liveness();
            default -> {
                try { yield Duration.parse(value); }
                catch (DateTimeParseException e) { throw new IllegalArgumentException("duration must be ISO-8601, refresh, or liveness"); }
            }
        };
        if (result.isNegative() || result.isZero()) throw new IllegalArgumentException("duration must be positive");
        return result;
    }

    private static boolean isCommand(String line) {
        return line.equals("motion on") || line.equals("motion off") || line.equals("disconnect")
                || line.equals("reconnect") || line.equals("status") || line.equals("quit");
    }

    private static void validateCondition(String condition) {
        if (condition.equals("connected") || condition.equals("disconnected")
                || condition.equals("motion-on") || condition.equals("motion-off")
                || condition.matches("publications>=[1-9][0-9]*")
                || condition.matches("sessions>=[1-9][0-9]*")) return;
        throw new IllegalArgumentException("unsupported await condition");
    }
}
