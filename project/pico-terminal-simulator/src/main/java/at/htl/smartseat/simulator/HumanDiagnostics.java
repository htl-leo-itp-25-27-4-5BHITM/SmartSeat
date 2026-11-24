package at.htl.smartseat.simulator;

import java.io.PrintWriter;
import java.time.Clock;
import java.time.Instant;

public final class HumanDiagnostics implements Diagnostics {
    private final PrintWriter output;
    private final Clock wallClock;
    private final MonotonicClock monotonicClock;
    private final long started;
    private final String runId;
    private final LogVerbosity verbosity;
    private final Redactor redactor;

    public HumanDiagnostics(PrintWriter output, Clock wallClock, MonotonicClock monotonicClock,
                            String runId, LogVerbosity verbosity, Redactor redactor) {
        this.output = output;
        this.wallClock = wallClock;
        this.monotonicClock = monotonicClock;
        this.started = monotonicClock.nowNanos();
        this.runId = runId;
        this.verbosity = verbosity;
        this.redactor = redactor;
    }

    @Override
    public synchronized void emit(DiagnosticEvent event) {
        if (event.level() == DiagnosticEvent.Level.DEBUG && verbosity != LogVerbosity.DEBUG) return;
        if (event.routineSuccess() && verbosity != LogVerbosity.DEBUG) return;
        long elapsedMs = Math.max(0, (monotonicClock.nowNanos() - started) / 1_000_000);
        StringBuilder line = new StringBuilder()
                .append("time=").append(Instant.now(wallClock))
                .append(" elapsed_ms=").append(elapsedMs)
                .append(" run=").append(runId)
                .append(" session=").append(event.session())
                .append(" level=").append(event.level())
                .append(" component=").append(event.component())
                .append(" event=").append(event.event());
        append(line, "message_kind", event.messageKind() == null ? null : event.messageKind().name().toLowerCase());
        append(line, "purpose", event.purpose() == null ? null : event.purpose().name().toLowerCase());
        append(line, "result", event.result());
        append(line, "reconnect_ms", event.reconnectDelayMillis());
        String detailKey = event.level() == DiagnosticEvent.Level.WARN
                || event.level() == DiagnosticEvent.Level.ERROR ? "error" : "detail";
        append(line, detailKey, redactor.sanitize(event.detail()));
        output.println(line);
        output.flush();
    }

    private static void append(StringBuilder line, String key, Object value) {
        if (value != null) line.append(' ').append(key).append('=').append(String.valueOf(value).replace(' ', '_'));
    }
}
