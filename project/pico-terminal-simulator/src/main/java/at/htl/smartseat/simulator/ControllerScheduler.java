package at.htl.smartseat.simulator;

import java.time.Duration;

public interface ControllerScheduler extends AutoCloseable {
    interface ScheduledTask { void cancel(); }
    ScheduledTask schedule(Duration delay, Runnable action);
    @Override default void close() {}
}
