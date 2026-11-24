package at.htl.smartseat.simulator;

import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Clock;

import static org.junit.jupiter.api.Assertions.*;

class HumanDiagnosticsTest {
    @Test
    void infoKeepsRoutineSuccessQuietAndDebugShowsTimingWithoutBackendClaim() {
        TestRuntime runtime = new TestRuntime();
        PublicationRequest request = new PayloadFormatter("1", SimulatorMode.ENVELOPE)
                .create(MessageKind.HEARTBEAT, PublicationPurpose.LIVENESS);
        DiagnosticEvent routine = new DiagnosticEvent(1, DiagnosticEvent.Level.DEBUG,
                "mqtt", "broker_puback", MessageKind.HEARTBEAT, PublicationPurpose.LIVENESS,
                "acknowledged", null, request, null, true);
        StringWriter infoText = new StringWriter();
        new HumanDiagnostics(new PrintWriter(infoText), Clock.systemUTC(), runtime, "run",
                LogVerbosity.INFO, new Redactor(new SecretConfig(null, null))).emit(routine);
        assertEquals("", infoText.toString());

        StringWriter debugText = new StringWriter();
        new HumanDiagnostics(new PrintWriter(debugText), Clock.systemUTC(), runtime, "run",
                LogVerbosity.DEBUG, new Redactor(new SecretConfig(null, null))).emit(routine);
        assertTrue(debugText.toString().contains("elapsed_ms="));
        assertTrue(debugText.toString().contains("event=broker_puback"));
        assertFalse(debugText.toString().toLowerCase().contains("backend"));
    }
}
