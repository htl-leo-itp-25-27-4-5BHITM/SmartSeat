package at.htl.smartseat.simulator;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SmartSeatSimulator {
    public static void main(String[] args) {
        int exit = new SmartSeatSimulator().run(args, System.getenv(),
                new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)),
                new PrintWriter(System.out, true), new PrintWriter(System.err, true));
        if (exit != 0) System.exit(exit);
    }

    int run(String[] args, Map<String, String> environment, BufferedReader input,
            PrintWriter output, PrintWriter error) {
        ConfigurationResolver.Result resolution;
        try {
            resolution = new ConfigurationResolver().resolve(args, environment, output, error);
        } catch (ConfigurationException e) {
            error.println("Configuration error: " + e.getMessage());
            return 2;
        }
        if (resolution.helpRequested()) return 0;

        try (SimulatorConfig config = resolution.config()) {
            String runId = UUID.randomUUID().toString().substring(0, 12);
            MonotonicClock monotonic = MonotonicClock.system();
            Redactor redactor = new Redactor(config.secrets());
            List<Diagnostics> outputs = new ArrayList<>();
            outputs.add(new HumanDiagnostics(output, Clock.systemUTC(), monotonic, runId,
                    config.verbosity(), redactor));
            if (config.evidence() != null) {
                try {
                    outputs.add(new EvidenceWriter(config.evidence(), Clock.systemUTC(), monotonic,
                            runId, config.seatId(), config.mode(), redactor));
                } catch (IOException e) {
                    error.println("Evidence error: destination must be a new writable file");
                    return 2;
                }
            }
            try (Diagnostics diagnostics = new CompositeDiagnostics(outputs);
                 SimulatorController controller = new SimulatorController(runId, config, monotonic,
                         new ExecutorControllerScheduler(), new PahoMqttSessionFactory(), diagnostics)) {
                diagnostics.emit(DiagnosticEvent.of(0, DiagnosticEvent.Level.INFO,
                        "system", "starting", "configured").detail(config.safeSummary()));
                controller.start();
                TerminalCommandProcessor commands = new TerminalCommandProcessor(controller, output);
                if (config.scenario() != null) {
                    return runScenario(config, controller, commands, output, error);
                }
                output.println(TerminalCommandProcessor.usage());
                String line;
                while ((line = input.readLine()) != null) {
                    if (commands.execute(line).quit()) break;
                }
                return 0;
            } catch (Exception e) {
                error.println("Simulator error: " + redactor.sanitize(e.getMessage()));
                return 1;
            }
        } catch (Exception e) {
            error.println("Simulator shutdown error");
            return 1;
        }
    }

    private int runScenario(SimulatorConfig config, SimulatorController controller,
                            TerminalCommandProcessor commands, PrintWriter output, PrintWriter error) {
        try {
            String text = new ScenarioLoader().load(config.scenario());
            Scenario scenario = new ScenarioParser().parse(text, config);
            return new ScenarioRunner(controller, commands, ScenarioRunner::sleep,
                    Duration.ofMillis(50), output).run(scenario);
        } catch (IOException | IllegalArgumentException e) {
            error.println("Scenario error: " + e.getMessage());
            return 2;
        }
    }
}
