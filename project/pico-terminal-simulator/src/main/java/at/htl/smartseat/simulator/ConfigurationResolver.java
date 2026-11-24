package at.htl.smartseat.simulator;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.io.PrintWriter;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Map;

public final class ConfigurationResolver {
    public record Result(SimulatorConfig config, boolean helpRequested) {}

    @Command(name = "pico-terminal-simulator", mixinStandardHelpOptions = true,
            description = "Simulates one SmartSeat Pico through the production MQTT contract.")
    static final class RawOptions {
        @Option(names = "--broker-host", description = "MQTT broker host (env SMARTSEAT_SIM_BROKER_HOST)") String brokerHost;
        @Option(names = "--broker-port", description = "MQTT broker port; default 1883") String brokerPort;
        @Option(names = "--username", description = "Optional MQTT username; environment use is safer") String username;
        @Option(names = "--password", description = "Optional MQTT password; environment use is safer") String password;
        @Option(names = "--seat-id", description = "Positive numeric seat id") String seatId;
        @Option(names = "--motion-refresh", description = "ISO-8601 duration; default PT5S") String motionRefresh;
        @Option(names = "--liveness", description = "ISO-8601 duration; default PT10S") String liveness;
        @Option(names = "--mode", description = "envelope or legacy") String mode;
        @Option(names = "--legacy", arity = "0..1", fallbackValue = "true", description = "Select legacy mode") Boolean legacy;
        @Option(names = "--log-level", description = "info or debug") String logLevel;
        @Option(names = "--debug", arity = "0..1", fallbackValue = "true", description = "Select debug logging") Boolean debug;
        @Option(names = "--scenario", description = "Named scenario or scenario file") String scenario;
        @Option(names = "--evidence", description = "New NDJSON evidence file (never overwritten)") String evidence;
    }

    public Result resolve(String[] args, Map<String, String> env, PrintWriter out, PrintWriter err) {
        RawOptions raw = new RawOptions();
        CommandLine command = new CommandLine(raw).setOut(out).setErr(err);
        CommandLine.ParseResult parsed;
        try {
            parsed = command.parseArgs(args);
        } catch (CommandLine.ParameterException e) {
            throw new ConfigurationException("invalid command line; use --help for supported options");
        }
        if (parsed.isUsageHelpRequested()) {
            command.usage(out);
            return new Result(null, true);
        }
        if (parsed.isVersionHelpRequested()) {
            out.println("SmartSeat Pico Terminal Simulator 1.0");
            return new Result(null, true);
        }

        String host = required(first(raw.brokerHost, env.get("SMARTSEAT_SIM_BROKER_HOST")), "broker host");
        String seat = required(first(raw.seatId, env.get("SMARTSEAT_SIM_SEAT_ID")), "seat id");
        if (!seat.matches("[1-9][0-9]*")) throw new ConfigurationException("seat id must be a positive integer string");
        int port = port(first(raw.brokerPort, env.get("SMARTSEAT_SIM_BROKER_PORT")));
        Duration refresh = duration(first(raw.motionRefresh, env.get("SMARTSEAT_SIM_MOTION_REFRESH")),
                SimulatorConfig.DEFAULT_REFRESH, "motion refresh");
        Duration liveness = duration(first(raw.liveness, env.get("SMARTSEAT_SIM_LIVENESS")),
                SimulatorConfig.DEFAULT_LIVENESS, "liveness");
        String modeText = Boolean.TRUE.equals(raw.legacy) ? "legacy" : first(raw.mode, env.get("SMARTSEAT_SIM_MODE"));
        String logText = Boolean.TRUE.equals(raw.debug) ? "debug" : first(raw.logLevel, env.get("SMARTSEAT_SIM_LOG_LEVEL"));
        String username = first(raw.username, env.get("SMARTSEAT_SIM_USERNAME"));
        String password = first(raw.password, env.get("SMARTSEAT_SIM_PASSWORD"));
        String scenario = first(raw.scenario, env.get("SMARTSEAT_SIM_SCENARIO"));
        String evidenceText = first(raw.evidence, env.get("SMARTSEAT_SIM_EVIDENCE"));
        Path evidence = null;
        try {
            if (evidenceText != null && !evidenceText.isBlank()) evidence = Path.of(evidenceText);
        } catch (InvalidPathException e) {
            throw new ConfigurationException("evidence destination is invalid");
        }
        return new Result(new SimulatorConfig(host, port, seat, refresh, liveness,
                SimulatorMode.parse(modeText), LogVerbosity.parse(logText), scenario, evidence,
                new SecretConfig(username, password)), false);
    }

    private static String first(String cli, String environment) {
        return cli != null ? cli : environment;
    }

    private static String required(String value, String label) {
        if (value == null || value.isBlank()) throw new ConfigurationException(label + " is required");
        return value.trim();
    }

    private static int port(String value) {
        if (value == null || value.isBlank()) return SimulatorConfig.DEFAULT_PORT;
        try {
            int parsed = Integer.parseInt(value);
            if (parsed < 1 || parsed > 65535) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException e) {
            throw new ConfigurationException("broker port must be between 1 and 65535");
        }
    }

    private static Duration duration(String value, Duration fallback, String label) {
        if (value == null || value.isBlank()) return fallback;
        try {
            Duration parsed = Duration.parse(value);
            if (parsed.isZero() || parsed.isNegative()) throw new DateTimeParseException("non-positive", value, 0);
            return parsed;
        } catch (DateTimeParseException | ArithmeticException e) {
            throw new ConfigurationException(label + " must be a positive ISO-8601 duration");
        }
    }
}
