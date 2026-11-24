package at.htl.smartseat.simulator;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class ExecutorControllerScheduler implements ControllerScheduler {
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "smartseat-simulator-controller");
        thread.setDaemon(true);
        return thread;
    });

    @Override
    public ScheduledTask schedule(Duration delay, Runnable action) {
        long nanos = Math.max(0, delay.toNanos());
        var future = executor.schedule(action, nanos, TimeUnit.NANOSECONDS);
        return () -> future.cancel(false);
    }

    @Override public void close() { executor.shutdownNow(); }
}
