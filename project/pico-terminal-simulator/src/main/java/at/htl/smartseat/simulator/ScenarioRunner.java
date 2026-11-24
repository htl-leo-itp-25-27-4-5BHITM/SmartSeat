package at.htl.smartseat.simulator;

import java.io.PrintWriter;
import java.time.Duration;

public final class ScenarioRunner {
    @FunctionalInterface public interface Waiter { void waitFor(Duration duration) throws InterruptedException; }

    private final SimulatorController controller;
    private final TerminalCommandProcessor commands;
    private final Waiter waiter;
    private final Duration pollInterval;
    private final PrintWriter output;

    public ScenarioRunner(SimulatorController controller, TerminalCommandProcessor commands,
                          Waiter waiter, Duration pollInterval, PrintWriter output) {
        this.controller = controller;
        this.commands = commands;
        this.waiter = waiter;
        this.pollInterval = pollInterval;
        this.output = output;
    }

    public int run(Scenario scenario) {
        try {
            for (Scenario.Step step : scenario.steps()) {
                if (step instanceof Scenario.CommandStep command) {
                    TerminalCommandProcessor.Result result = commands.execute(command.command());
                    if (!result.accepted()) return fail("scenario command rejected");
                    if (result.quit()) return 0;
                } else if (step instanceof Scenario.WaitStep wait) {
                    waiter.waitFor(wait.duration());
                } else if (step instanceof Scenario.AwaitStep await) {
                    if (!await(await.condition(), await.timeout())) {
                        return fail("await timed out: " + await.condition());
                    }
                }
            }
            return 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return fail("scenario interrupted");
        } catch (RuntimeException e) {
            return fail("scenario failed: " + e.getMessage());
        }
    }

    private boolean await(String condition, Duration timeout) throws InterruptedException {
        long elapsed = 0;
        long timeoutNanos = timeout.toNanos();
        long pollNanos = Math.max(1, pollInterval.toNanos());
        while (elapsed <= timeoutNanos) {
            if (matches(condition, controller.status())) return true;
            long remaining = timeoutNanos - elapsed;
            if (remaining <= 0) return false;
            long step = Math.min(pollNanos, remaining);
            waiter.waitFor(Duration.ofNanos(step));
            elapsed += step;
        }
        return false;
    }

    static boolean matches(String condition, SimulatorStatus status) {
        if (condition.equals("connected")) return status.connection().equals("connected");
        if (condition.equals("disconnected")) return status.connection().equals("disconnected");
        if (condition.equals("motion-on")) return status.motion();
        if (condition.equals("motion-off")) return !status.motion();
        if (condition.startsWith("publications>=")) {
            return status.acknowledgedPublications() >= Long.parseLong(condition.substring(14));
        }
        if (condition.startsWith("sessions>=")) {
            return status.successfulSessions() >= Long.parseLong(condition.substring(10));
        }
        return false;
    }

    private int fail(String message) {
        output.println(message);
        output.flush();
        return 2;
    }

    public static void sleep(Duration duration) throws InterruptedException {
        Thread.sleep(duration.toMillis(), duration.toNanosPart() % 1_000_000);
    }
}
