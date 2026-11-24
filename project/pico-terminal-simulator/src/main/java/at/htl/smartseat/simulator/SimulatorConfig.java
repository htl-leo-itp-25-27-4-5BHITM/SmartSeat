package at.htl.smartseat.simulator;

import java.nio.file.Path;
import java.time.Duration;

public final class SimulatorConfig implements AutoCloseable {
    public static final int DEFAULT_PORT = 1883;
    public static final Duration DEFAULT_REFRESH = Duration.ofSeconds(5);
    public static final Duration DEFAULT_LIVENESS = Duration.ofSeconds(10);

    private final String brokerHost;
    private final int brokerPort;
    private final String seatId;
    private final Duration motionRefresh;
    private final Duration liveness;
    private final SimulatorMode mode;
    private final LogVerbosity verbosity;
    private final String scenario;
    private final Path evidence;
    private final SecretConfig secrets;

    public SimulatorConfig(String brokerHost, int brokerPort, String seatId,
                           Duration motionRefresh, Duration liveness, SimulatorMode mode,
                           LogVerbosity verbosity, String scenario, Path evidence,
                           SecretConfig secrets) {
        this.brokerHost = brokerHost;
        this.brokerPort = brokerPort;
        this.seatId = seatId;
        this.motionRefresh = motionRefresh;
        this.liveness = liveness;
        this.mode = mode;
        this.verbosity = verbosity;
        this.scenario = scenario;
        this.evidence = evidence;
        this.secrets = secrets;
    }

    public String brokerHost() { return brokerHost; }
    public int brokerPort() { return brokerPort; }
    public String seatId() { return seatId; }
    public Duration motionRefresh() { return motionRefresh; }
    public Duration liveness() { return liveness; }
    public SimulatorMode mode() { return mode; }
    public LogVerbosity verbosity() { return verbosity; }
    public String scenario() { return scenario; }
    public Path evidence() { return evidence; }
    SecretConfig secrets() { return secrets; }

    public String safeSummary() {
        return "broker=" + brokerHost + ":" + brokerPort
                + " seat=" + seatId + " mode=" + mode.name().toLowerCase()
                + " refresh=" + motionRefresh + " liveness=" + liveness
                + " logging=" + verbosity.name().toLowerCase() + " " + secrets;
    }

    @Override public String toString() { return safeSummary(); }
    @Override public void close() { secrets.close(); }
}
