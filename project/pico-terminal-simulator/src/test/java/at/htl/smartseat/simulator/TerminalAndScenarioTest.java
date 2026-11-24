package at.htl.smartseat.simulator;

import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TerminalAndScenarioTest {
    @Test
    void everyInteractiveCommandAndUnknownInputUsesControllerWithoutAccidentalPublish() {
        TestRuntime runtime = new TestRuntime();
        TestRuntime.FakeFactory factory = new TestRuntime.FakeFactory();
        SimulatorController controller = controller(runtime, factory);
        controller.start();
        factory.latest().connected();
        factory.latest().ackLast();
        int before = factory.latest().publications.size();
        StringWriter text = new StringWriter();
        TerminalCommandProcessor commands = new TerminalCommandProcessor(controller, new PrintWriter(text));
        assertFalse(commands.execute("unknown").accepted());
        assertEquals(before, factory.latest().publications.size());
        assertTrue(commands.execute("status").accepted());
        assertTrue(text.toString().contains("connection=connected"));
        commands.execute("motion on");
        commands.execute("motion on");
        commands.execute("motion off");
        commands.execute("disconnect");
        commands.execute("disconnect");
        commands.execute("reconnect");
        assertTrue(commands.execute("quit").quit());
        controller.close();
    }

    @Test
    void parserSupportsSymbolicWaitsAndBoundedAwaits() {
        SimulatorConfig config = config();
        Scenario scenario = new ScenarioParser().parse("""
                # deterministic scenario
                motion on
                wait refresh
                await publications>=2 liveness
                motion off
                quit
                """, config);
        assertEquals(5, scenario.steps().size());
        assertEquals(Duration.ofSeconds(15), scenario.maximumRuntime());
        assertThrows(IllegalArgumentException.class,
                () -> new ScenarioParser().parse("await connected", config));
        assertThrows(IllegalArgumentException.class,
                () -> new ScenarioParser().parse("wait PT11M", config));
        assertThrows(IllegalArgumentException.class,
                () -> new ScenarioParser().parse("publish arbitrary", config));
    }

    @Test
    void namedScenariosAllParseAndContainAssertions() throws Exception {
        ScenarioLoader loader = new ScenarioLoader();
        for (String name : List.of("idle-heartbeat", "continuous-motion", "shared-deadline",
                "motion-ending-between-deadlines", "delayed-reconnect", "active-reconnect",
                "inactive-reconnect", "multiple-sessions-no-replay")) {
            String text = loader.load(name);
            Scenario scenario = new ScenarioParser().parse(text, config());
            assertTrue(scenario.steps().stream().anyMatch(Scenario.AwaitStep.class::isInstance), name);
        }
    }

    @Test
    void runnerUsesManualClockAndReturnsNonZeroOnTimeout() {
        TestRuntime runtime = new TestRuntime();
        TestRuntime.FakeFactory factory = new TestRuntime.FakeFactory();
        SimulatorController controller = controller(runtime, factory);
        StringWriter text = new StringWriter();
        TerminalCommandProcessor commands = new TerminalCommandProcessor(controller, new PrintWriter(text));
        controller.start();
        factory.latest().connected();
        factory.latest().ackLast();
        Scenario success = new ScenarioParser().parse("motion on\nawait motion-on PT1S\nquit", config());
        ScenarioRunner runner = new ScenarioRunner(controller, commands, runtime::advance,
                Duration.ofMillis(10), new PrintWriter(text));
        assertEquals(0, runner.run(success));
        Scenario failure = new ScenarioParser().parse("await sessions>=9 PT1S", config());
        assertEquals(2, runner.run(failure));
        assertTrue(text.toString().contains("timed out"));
        controller.close();
    }

    private static SimulatorController controller(TestRuntime runtime, TestRuntime.FakeFactory factory) {
        return new SimulatorController("run", config(), runtime, runtime, factory, Diagnostics.none());
    }
    private static SimulatorConfig config() {
        return new SimulatorConfig("localhost", 1883, "1", Duration.ofSeconds(5), Duration.ofSeconds(10),
                SimulatorMode.ENVELOPE, LogVerbosity.DEBUG, null, null, new SecretConfig(null, null));
    }
}
