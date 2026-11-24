package at.htl.smartseat.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DiagnosticsSecurityTest {
    @TempDir Path temporary;

    @Test
    void configurationLogsExceptionsAndEvidenceRedactBothCredentialSentinels() throws Exception {
        String username = "UNIQUE_USERNAME_SENTINEL";
        String password = "UNIQUE_PASSWORD_SENTINEL";
        try (SecretConfig secrets = new SecretConfig(username, password)) {
            SimulatorConfig config = new SimulatorConfig("localhost", 1883, "1",
                    SimulatorConfig.DEFAULT_REFRESH, SimulatorConfig.DEFAULT_LIVENESS,
                    SimulatorMode.ENVELOPE, LogVerbosity.DEBUG, null, null, secrets);
            Redactor redactor = new Redactor(secrets);
            StringWriter humanText = new StringWriter();
            TestRuntime runtime = new TestRuntime();
            HumanDiagnostics human = new HumanDiagnostics(new PrintWriter(humanText), Clock.systemUTC(),
                    runtime, "run", LogVerbosity.DEBUG, redactor);
            Path evidencePath = temporary.resolve("evidence.ndjson");
            try (EvidenceWriter evidence = new EvidenceWriter(evidencePath, Clock.systemUTC(), runtime,
                    "run", "1", SimulatorMode.ENVELOPE, redactor)) {
                PublicationRequest publication = new PayloadFormatter("1", SimulatorMode.ENVELOPE)
                        .create(MessageKind.MOTION, PublicationPurpose.MOTION_CHANGE);
                DiagnosticEvent event = DiagnosticEvent.of(1, DiagnosticEvent.Level.ERROR,
                        "mqtt", "failure", "failed").detail(username + " " + password);
                human.emit(event);
                evidence.emit(event);
                evidence.emit(new DiagnosticEvent(1, DiagnosticEvent.Level.DEBUG, "mqtt",
                        "publication_queued", MessageKind.MOTION, PublicationPurpose.MOTION_CHANGE,
                        "queued", null, publication, null, false));
                evidence.emit(new DiagnosticEvent(1, DiagnosticEvent.Level.DEBUG, "mqtt",
                        "broker_puback", MessageKind.MOTION, PublicationPurpose.MOTION_CHANGE,
                        "acknowledged", null, publication, null, false));
                evidence.emit(DiagnosticEvent.of(1, DiagnosticEvent.Level.WARN, "mqtt",
                        "connection_lost", "retry_scheduled").reconnect(1_000));
                human.emit(DiagnosticEvent.of(0, DiagnosticEvent.Level.INFO,
                        "system", "config", "ok").detail(config.safeSummary()));
            }
            String all = humanText + Files.readString(evidencePath);
            assertFalse(all.contains(username));
            assertFalse(all.contains(password));
            assertTrue(all.contains("<redacted>"));
            assertTrue(all.contains("publication_queued"));
            assertTrue(all.contains("broker_puback"));
            assertTrue(all.contains("connection_lost"));
            assertTrue(all.contains("\"topic\":\"pico-data\""));
            assertTrue(all.contains("\"qos\":1"));
            assertTrue(all.contains("\"retain\":false"));
            assertTrue(all.contains("\"payload\":"));
            assertThrows(java.nio.file.FileAlreadyExistsException.class, () ->
                    new EvidenceWriter(evidencePath, Clock.systemUTC(), runtime,
                            "run", "1", SimulatorMode.ENVELOPE, redactor));
            Map<?, ?> record = new ObjectMapper().readValue(Files.readAllLines(evidencePath).getFirst(), Map.class);
            assertEquals(1, record.get("schemaVersion"));
            assertFalse(record.containsKey("username"));
            assertFalse(record.containsKey("password"));
            assertFalse(record.containsKey("connection"));
        }
    }

    @Test
    void cliAndEnvironmentErrorsNeverEchoCredentialValues() {
        String username = "CLI_USER_SENTINEL";
        String password = "ENV_PASS_SENTINEL";
        StringWriter output = new StringWriter();
        StringWriter error = new StringWriter();
        int exit = new SmartSeatSimulator().run(
                new String[]{"--username", username, "--seat-id", "broken"},
                Map.of("SMARTSEAT_SIM_PASSWORD", password),
                new java.io.BufferedReader(new java.io.StringReader("")),
                new PrintWriter(output), new PrintWriter(error));
        String generated = output + error.toString();
        assertEquals(2, exit);
        assertFalse(generated.contains(username));
        assertFalse(generated.contains(password));
    }
}
