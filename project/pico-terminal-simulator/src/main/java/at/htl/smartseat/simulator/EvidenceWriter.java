package at.htl.smartseat.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

public final class EvidenceWriter implements Diagnostics {
    public static final int SCHEMA_VERSION = 1;
    private final BufferedWriter writer;
    private final ObjectMapper json = new ObjectMapper();
    private final Clock clock;
    private final MonotonicClock monotonicClock;
    private final long started;
    private final String runId;
    private final String seatId;
    private final SimulatorMode mode;
    private final Redactor redactor;

    public EvidenceWriter(Path destination, Clock clock, MonotonicClock monotonicClock,
                          String runId, String seatId, SimulatorMode mode, Redactor redactor) throws IOException {
        this.writer = Files.newBufferedWriter(destination, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        this.clock = clock;
        this.monotonicClock = monotonicClock;
        this.started = monotonicClock.nowNanos();
        this.runId = runId;
        this.seatId = seatId;
        this.mode = mode;
        this.redactor = redactor;
    }

    @Override
    public synchronized void emit(DiagnosticEvent event) {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("schemaVersion", SCHEMA_VERSION);
        record.put("time", Instant.now(clock).toString());
        record.put("elapsedMillis", Math.max(0, (monotonicClock.nowNanos() - started) / 1_000_000));
        record.put("runId", runId);
        record.put("session", event.session());
        record.put("seatId", seatId);
        record.put("mode", mode.name().toLowerCase());
        record.put("component", event.component());
        record.put("event", event.event());
        put(record, "messageKind", event.messageKind() == null ? null : event.messageKind().name().toLowerCase());
        put(record, "purpose", event.purpose() == null ? null : event.purpose().name().toLowerCase());
        put(record, "result", event.result());
        put(record, "detail", redactor.sanitize(event.detail()));
        put(record, "reconnectDelayMillis", event.reconnectDelayMillis());
        if (event.publication() != null) {
            PublicationRequest request = event.publication();
            record.put("topic", request.topic());
            record.put("qos", request.qos());
            record.put("retain", request.retain());
            record.put("payload", request.payloadText());
        }
        try {
            writer.write(json.writeValueAsString(record));
            writer.newLine();
            writer.flush();
        } catch (IOException e) {
            throw new IllegalStateException("evidence write failed", e);
        }
    }

    private static void put(Map<String, Object> map, String key, Object value) {
        if (value != null) map.put(key, value);
    }

    @Override public synchronized void close() throws IOException { writer.close(); }
}
