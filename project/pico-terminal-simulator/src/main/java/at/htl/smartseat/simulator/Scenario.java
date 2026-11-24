package at.htl.smartseat.simulator;

import java.time.Duration;
import java.util.List;

public record Scenario(List<Step> steps, Duration maximumRuntime) {
    public sealed interface Step permits CommandStep, WaitStep, AwaitStep {}
    public record CommandStep(String command) implements Step {}
    public record WaitStep(Duration duration) implements Step {}
    public record AwaitStep(String condition, Duration timeout) implements Step {}
}
