package at.htl.smartseat.simulator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationResolverTest {
    private final ConfigurationResolver resolver = new ConfigurationResolver();

    @Test
    void defaultsAndAnonymousBroker() {
        SimulatorConfig config = resolve(new String[]{"--broker-host", "localhost", "--seat-id", "7"}, Map.of());
        assertEquals(1883, config.brokerPort());
        assertEquals(Duration.ofSeconds(5), config.motionRefresh());
        assertEquals(Duration.ofSeconds(10), config.liveness());
        assertEquals(SimulatorMode.ENVELOPE, config.mode());
        assertTrue(config.secrets().anonymous());
    }

    @Test
    void cliOverridesEveryEnvironmentValue() {
        Map<String, String> env = new HashMap<>();
        env.put("SMARTSEAT_SIM_BROKER_HOST", "environment");
        env.put("SMARTSEAT_SIM_BROKER_PORT", "1884");
        env.put("SMARTSEAT_SIM_SEAT_ID", "1");
        env.put("SMARTSEAT_SIM_MOTION_REFRESH", "PT9S");
        env.put("SMARTSEAT_SIM_LIVENESS", "PT19S");
        env.put("SMARTSEAT_SIM_MODE", "legacy");
        env.put("SMARTSEAT_SIM_LOG_LEVEL", "debug");
        SimulatorConfig config = resolve(new String[]{"--broker-host", "cli", "--broker-port", "1885",
                "--seat-id", "2", "--motion-refresh", "PT3S", "--liveness", "PT8S",
                "--mode", "envelope", "--log-level", "info"}, env);
        assertEquals("cli", config.brokerHost());
        assertEquals(1885, config.brokerPort());
        assertEquals("2", config.seatId());
        assertEquals(Duration.ofSeconds(3), config.motionRefresh());
        assertEquals(Duration.ofSeconds(8), config.liveness());
        assertEquals(SimulatorMode.ENVELOPE, config.mode());
        assertEquals(LogVerbosity.INFO, config.verbosity());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "65536", "words"})
    void rejectsInvalidPorts(String port) {
        assertInvalid(new String[]{"--broker-host", "localhost", "--seat-id", "1", "--broker-port", port});
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.5", "seat", "01"})
    void rejectsInvalidSeatIds(String id) {
        assertInvalid(new String[]{"--broker-host", "localhost", "--seat-id", id});
    }

    @ParameterizedTest
    @ValueSource(strings = {"PT0S", "-PT1S", "5", "forever"})
    void rejectsInvalidDurations(String value) {
        assertInvalid(new String[]{"--broker-host", "localhost", "--seat-id", "1", "--liveness", value});
    }

    @Test
    void rejectsMissingRequiredValuesBeforeConnection() {
        assertInvalid(new String[]{"--seat-id", "1"});
        assertInvalid(new String[]{"--broker-host", "localhost"});
    }

    @Test
    void helpNeedsNoConnectionConfiguration() {
        StringWriter output = new StringWriter();
        var result = resolver.resolve(new String[]{"--help"}, Map.of(), new PrintWriter(output), new PrintWriter(new StringWriter()));
        assertTrue(result.helpRequested());
        assertTrue(output.toString().contains("--broker-host"));
    }

    private SimulatorConfig resolve(String[] args, Map<String, String> env) {
        return resolver.resolve(args, env, new PrintWriter(new StringWriter()),
                new PrintWriter(new StringWriter())).config();
    }
    private void assertInvalid(String[] args) {
        assertThrows(ConfigurationException.class, () -> resolve(args, Map.of()));
    }
}
