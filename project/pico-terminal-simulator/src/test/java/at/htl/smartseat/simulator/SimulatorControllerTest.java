package at.htl.smartseat.simulator;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SimulatorControllerTest {
    private record Fixture(TestRuntime runtime, TestRuntime.FakeFactory factory,
                           List<DiagnosticEvent> events, SimulatorController controller) implements AutoCloseable {
        TestRuntime.FakeSession connect(boolean motion) {
            controller.start();
            if (motion) controller.motion(true);
            TestRuntime.FakeSession session = factory.latest();
            session.connected();
            return session;
        }
        @Override public void close() { controller.close(); }
    }

    @Test
    void idleCadenceAdvancesOnlyFromPubAck() {
        try (Fixture fixture = fixture(SimulatorMode.ENVELOPE)) {
            TestRuntime.FakeSession session = fixture.connect(false);
            assertEquals(List.of(MessageKind.HEARTBEAT), kinds(session));
            fixture.runtime.advance(Duration.ofSeconds(30));
            assertEquals(1, session.publications.size(), "queueing alone must not advance liveness");
            session.ackLast();
            fixture.runtime.advance(Duration.ofSeconds(10).minusNanos(1));
            assertEquals(1, session.publications.size());
            fixture.runtime.advance(Duration.ofNanos(1));
            assertEquals(List.of(MessageKind.HEARTBEAT, MessageKind.HEARTBEAT), kinds(session));
        }
    }

    @Test
    void continuousMotionRefreshesWithoutRedundantHeartbeat() {
        try (Fixture fixture = fixture(SimulatorMode.ENVELOPE)) {
            TestRuntime.FakeSession session = fixture.connect(true);
            assertEquals(MessageKind.MOTION, session.publications.getFirst().kind());
            session.ackLast();
            fixture.runtime.advance(Duration.ofSeconds(5));
            assertEquals(2, session.publications.size());
            assertEquals(PublicationPurpose.MOTION_REFRESH, session.publications.getLast().purpose());
            session.ackLast();
            fixture.runtime.advance(Duration.ofSeconds(5));
            assertEquals(3, session.publications.size());
            assertEquals(MessageKind.MOTION, session.publications.getLast().kind());
            assertFalse(kinds(session).contains(MessageKind.HEARTBEAT));
        }
    }

    @Test
    void motionWinsAnExactlySharedRefreshAndLivenessDeadline() {
        try (Fixture fixture = fixture(SimulatorMode.ENVELOPE, Duration.ofSeconds(5), Duration.ofSeconds(5))) {
            TestRuntime.FakeSession session = fixture.connect(true);
            session.ackLast();
            fixture.runtime.advance(Duration.ofSeconds(5));
            assertEquals(2, session.publications.size());
            assertEquals(MessageKind.MOTION, session.publications.getLast().kind());
            assertEquals(PublicationPurpose.MOTION_REFRESH, session.publications.getLast().purpose());
            assertFalse(kinds(session).contains(MessageKind.HEARTBEAT));
        }
    }

    @Test
    void oneInflightBlocksFurtherMessagesUntilAcknowledged() {
        try (Fixture fixture = fixture(SimulatorMode.ENVELOPE)) {
            TestRuntime.FakeSession session = fixture.connect(true);
            fixture.runtime.advance(Duration.ofMinutes(1));
            fixture.controller.motion(false);
            fixture.controller.motion(true);
            assertEquals(1, session.publications.size());
            session.ackLast();
            assertEquals(2, session.publications.size(), "current motion is evaluated after the ack");
        }
    }

    @Test
    void motionEndingSendsNoFalsePayloadAndHeartbeatAtLiveness() {
        try (Fixture fixture = fixture(SimulatorMode.ENVELOPE)) {
            TestRuntime.FakeSession session = fixture.connect(true);
            session.ackLast();
            fixture.controller.motion(false);
            assertEquals(1, session.publications.size());
            fixture.runtime.advance(Duration.ofSeconds(10));
            assertEquals(MessageKind.HEARTBEAT, session.publications.getLast().kind());
            assertFalse(session.publications.stream().anyMatch(p -> p.payloadText().contains("false")));
        }
    }

    @Test
    void queueRejectionRetriesFreshCurrentState() {
        try (Fixture fixture = fixture(SimulatorMode.ENVELOPE)) {
            fixture.controller.start();
            TestRuntime.FakeSession session = fixture.factory.latest();
            session.queueRejected = true;
            fixture.controller.motion(true);
            session.connected();
            assertTrue(session.publications.isEmpty());
            fixture.controller.motion(false);
            session.queueRejected = false;
            fixture.runtime.advance(Duration.ofSeconds(1));
            assertEquals(MessageKind.HEARTBEAT, session.publications.getFirst().kind());
        }
    }

    @Test
    void failedAcknowledgmentCreatesFreshSessionAndRejectsOldCallback() {
        try (Fixture fixture = fixture(SimulatorMode.ENVELOPE)) {
            TestRuntime.FakeSession old = fixture.connect(true);
            MqttSession.PublicationListener stale = old.callbacks.getFirst();
            old.failLast();
            assertTrue(old.closed);
            fixture.runtime.advance(Duration.ofSeconds(1));
            TestRuntime.FakeSession current = fixture.factory.latest();
            current.connected();
            assertEquals(2, current.generation);
            long acknowledged = fixture.controller.status().acknowledgedPublications();
            stale.onPubAck();
            assertEquals(acknowledged, fixture.controller.status().acknowledgedPublications());
            assertEquals(1, current.publications.size());
        }
    }

    @Test
    void legacyIdleAndInactiveReconnectPublishNothing() {
        try (Fixture fixture = fixture(SimulatorMode.LEGACY)) {
            TestRuntime.FakeSession first = fixture.connect(false);
            assertTrue(first.publications.isEmpty());
            fixture.runtime.advance(Duration.ofMinutes(1));
            assertTrue(first.publications.isEmpty());
            fixture.controller.disconnect();
            fixture.controller.reconnect();
            TestRuntime.FakeSession second = fixture.factory.latest();
            second.connected();
            assertTrue(second.publications.isEmpty());
            fixture.controller.motion(true);
            assertEquals("{\"id\":\"1\",\"motion\":true}", second.publications.getFirst().payloadText());
        }
    }

    @Test
    void activeReconnectUsesCurrentStateAndOfflinePulseIsNotReplayed() {
        try (Fixture fixture = fixture(SimulatorMode.ENVELOPE)) {
            TestRuntime.FakeSession first = fixture.connect(false);
            first.ackLast();
            fixture.controller.disconnect();
            fixture.controller.motion(true);
            fixture.controller.motion(false);
            fixture.runtime.advance(Duration.ofSeconds(20));
            fixture.controller.reconnect();
            TestRuntime.FakeSession second = fixture.factory.latest();
            second.connected();
            assertEquals(1, second.publications.size());
            assertEquals(MessageKind.HEARTBEAT, second.publications.getFirst().kind());
            second.ackLast();
            fixture.controller.disconnect();
            fixture.controller.motion(true);
            fixture.controller.reconnect();
            TestRuntime.FakeSession third = fixture.factory.latest();
            third.connected();
            assertEquals(MessageKind.MOTION, third.publications.getFirst().kind());
        }
    }

    @Test
    void unexpectedLossUsesCappedExponentialRetry() {
        try (Fixture fixture = fixture(SimulatorMode.ENVELOPE)) {
            TestRuntime.FakeSession session = fixture.connect(false);
            for (int attempt = 0; attempt < 7; attempt++) {
                session.connectionLost();
                long expected = Math.min(1L << attempt, 30);
                fixture.runtime.advance(Duration.ofSeconds(expected).minusNanos(1));
                assertSame(session, fixture.factory.latest());
                fixture.runtime.advance(Duration.ofNanos(1));
                session = fixture.factory.latest();
                session.listener.onConnectFailure(new RuntimeException("no broker"));
            }
            assertTrue(fixture.events.stream().filter(e -> e.reconnectDelayMillis() != null)
                    .allMatch(e -> e.reconnectDelayMillis() <= 30_000));
        }
    }

    @Test
    void separateModesCanUseDistinctSeatIds() {
        PublicationRequest envelope = new PayloadFormatter("11", SimulatorMode.ENVELOPE)
                .create(MessageKind.MOTION, PublicationPurpose.MOTION_CHANGE);
        PublicationRequest legacy = new PayloadFormatter("12", SimulatorMode.LEGACY)
                .create(MessageKind.MOTION, PublicationPurpose.MOTION_CHANGE);
        assertTrue(envelope.payloadText().contains("\"11\""));
        assertTrue(legacy.payloadText().contains("\"12\""));
        assertNotEquals(envelope.payloadText(), legacy.payloadText());
    }

    private Fixture fixture(SimulatorMode mode) {
        return fixture(mode, Duration.ofSeconds(5), Duration.ofSeconds(10));
    }

    private Fixture fixture(SimulatorMode mode, Duration refresh, Duration liveness) {
        TestRuntime runtime = new TestRuntime();
        TestRuntime.FakeFactory factory = new TestRuntime.FakeFactory();
        List<DiagnosticEvent> events = new ArrayList<>();
        SimulatorConfig config = new SimulatorConfig("localhost", 1883, "1",
                refresh, liveness, mode, LogVerbosity.DEBUG,
                null, null, new SecretConfig(null, null));
        return new Fixture(runtime, factory, events,
                new SimulatorController("test-run", config, runtime, runtime, factory, events::add));
    }

    private static List<MessageKind> kinds(TestRuntime.FakeSession session) {
        return session.publications.stream().map(PublicationRequest::kind).toList();
    }
}
