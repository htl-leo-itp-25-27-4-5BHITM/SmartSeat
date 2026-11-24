package at.htl.smartseat.simulator;

import java.time.Duration;
import java.util.Objects;

/** All commands, timers and MQTT callbacks are serialized through this monitor. */
public final class SimulatorController implements AutoCloseable {
    private static final long NEVER = Long.MAX_VALUE;
    private static final Duration INITIAL_RETRY = Duration.ofSeconds(1);
    private static final Duration MAX_RETRY = Duration.ofSeconds(30);

    enum ConnectionState { DISCONNECTED, CONNECTING, CONNECTED, CLOSED }
    private record InFlight(long generation, long sequence, PublicationRequest request) {}

    private final String runId;
    private final SimulatorConfig config;
    private final PayloadFormatter formatter;
    private final MonotonicClock clock;
    private final ControllerScheduler scheduler;
    private final MqttSessionFactory sessionFactory;
    private final Diagnostics diagnostics;

    private ConnectionState connection = ConnectionState.DISCONNECTED;
    private boolean connectionDesired;
    private boolean motion;
    private boolean pendingMotionChange;
    private long generation;
    private long sequence;
    private long successfulSessions;
    private long queuedPublications;
    private long acknowledgedPublications;
    private MqttSession session;
    private InFlight inFlight;
    private long nextMotionRefresh = NEVER;
    private long nextLiveness = NEVER;
    private long publicationRetry = NEVER;
    private long connectionRetry = NEVER;
    private Duration retryDelay = INITIAL_RETRY;
    private long timerRevision;
    private ControllerScheduler.ScheduledTask timer;

    public SimulatorController(String runId, SimulatorConfig config, MonotonicClock clock,
                               ControllerScheduler scheduler, MqttSessionFactory sessionFactory,
                               Diagnostics diagnostics) {
        this.runId = Objects.requireNonNull(runId);
        this.config = Objects.requireNonNull(config);
        this.formatter = new PayloadFormatter(config.seatId(), config.mode());
        this.clock = Objects.requireNonNull(clock);
        this.scheduler = Objects.requireNonNull(scheduler);
        this.sessionFactory = Objects.requireNonNull(sessionFactory);
        this.diagnostics = Objects.requireNonNull(diagnostics);
    }

    public synchronized void start() {
        ensureOpen();
        if (connectionDesired) return;
        connectionDesired = true;
        connectNow();
    }

    public synchronized void motion(boolean active) {
        ensureOpen();
        if (motion == active) {
            diagnostics.emit(DiagnosticEvent.of(generation, DiagnosticEvent.Level.INFO,
                    "command", "motion_unchanged", active ? "on" : "off"));
            return;
        }
        motion = active;
        pendingMotionChange = active;
        long now = clock.nowNanos();
        nextMotionRefresh = active ? add(now, config.motionRefresh()) : NEVER;
        diagnostics.emit(DiagnosticEvent.of(generation, DiagnosticEvent.Level.INFO,
                "sensor", "motion_changed", active ? "on" : "off"));
        evaluate(now);
        reschedule();
    }

    public synchronized void disconnect() {
        ensureOpen();
        if (!connectionDesired && connection == ConnectionState.DISCONNECTED) return;
        connectionDesired = false;
        invalidateSession("intentional_disconnect", false);
        diagnostics.emit(DiagnosticEvent.of(generation, DiagnosticEvent.Level.INFO,
                "mqtt", "disconnected", "intentional"));
    }

    public synchronized void reconnect() {
        ensureOpen();
        if (connectionDesired && connection != ConnectionState.DISCONNECTED) return;
        connectionDesired = true;
        connectionRetry = NEVER;
        retryDelay = INITIAL_RETRY;
        connectNow();
    }

    public synchronized SimulatorStatus status() {
        String current = inFlight == null ? "none" : inFlight.request().kind().name().toLowerCase();
        return new SimulatorStatus(runId, generation, connection.name().toLowerCase(), connectionDesired,
                motion, current, acknowledgedPublications, queuedPublications, successfulSessions);
    }

    private void connectNow() {
        if (!connectionDesired || connection == ConnectionState.CLOSED) return;
        closeSession();
        clearSessionDeadlines();
        generation++;
        long token = generation;
        connection = ConnectionState.CONNECTING;
        diagnostics.emit(DiagnosticEvent.of(token, DiagnosticEvent.Level.INFO,
                "mqtt", "connect_attempt", "started"));
        try {
            session = sessionFactory.create(runId, token, config, new MqttSessionFactory.Listener() {
                @Override public void onConnected() { connected(token); }
                @Override public void onConnectFailure(Throwable error) { connectFailure(token, error); }
                @Override public void onConnectionLost(Throwable error) { connectionLost(token, error); }
            });
            session.connect();
        } catch (Exception error) {
            scheduleConnectionRetry(token, "connect_start_failed", error);
        }
    }

    private synchronized void connected(long token) {
        if (token != generation || connection != ConnectionState.CONNECTING || !connectionDesired) return;
        connection = ConnectionState.CONNECTED;
        successfulSessions++;
        retryDelay = INITIAL_RETRY;
        connectionRetry = NEVER;
        diagnostics.emit(DiagnosticEvent.of(token, DiagnosticEvent.Level.INFO,
                "mqtt", "connected", "success"));
        long now = clock.nowNanos();
        nextMotionRefresh = motion ? add(now, config.motionRefresh()) : NEVER;
        nextLiveness = NEVER;
        // The connection publication samples current state, so an earlier offline/connecting
        // transition must not be emitted a second time after this publication is acknowledged.
        pendingMotionChange = false;
        if (motion) attempt(MessageKind.MOTION, PublicationPurpose.CONNECTION, now);
        else if (config.mode() == SimulatorMode.ENVELOPE) attempt(MessageKind.HEARTBEAT, PublicationPurpose.CONNECTION, now);
        reschedule();
    }

    private synchronized void connectFailure(long token, Throwable error) {
        if (token != generation || connection != ConnectionState.CONNECTING) return;
        scheduleConnectionRetry(token, "connect_failed", error);
    }

    private synchronized void connectionLost(long token, Throwable error) {
        if (token != generation || connection == ConnectionState.DISCONNECTED || connection == ConnectionState.CLOSED) return;
        diagnostics.emit(DiagnosticEvent.of(token, DiagnosticEvent.Level.WARN,
                "mqtt", "connection_lost", "failed").detail(safeMessage(error)));
        invalidateSession("connection_lost", true);
    }

    private void scheduleConnectionRetry(long token, String event, Throwable error) {
        if (token != generation || connection == ConnectionState.CLOSED) return;
        closeSession();
        connection = ConnectionState.DISCONNECTED;
        clearSessionDeadlines();
        if (!connectionDesired) return;
        long delayMillis = retryDelay.toMillis();
        connectionRetry = add(clock.nowNanos(), retryDelay);
        diagnostics.emit(DiagnosticEvent.of(token, DiagnosticEvent.Level.WARN,
                "mqtt", event, "retry_scheduled").detail(safeMessage(error)).reconnect(delayMillis));
        retryDelay = retryDelay.multipliedBy(2).compareTo(MAX_RETRY) > 0 ? MAX_RETRY : retryDelay.multipliedBy(2);
        reschedule();
    }

    private void invalidateSession(String event, boolean retry) {
        closeSession();
        connection = ConnectionState.DISCONNECTED;
        clearSessionDeadlines();
        if (retry && connectionDesired) {
            long delayMillis = retryDelay.toMillis();
            connectionRetry = add(clock.nowNanos(), retryDelay);
            diagnostics.emit(DiagnosticEvent.of(generation, DiagnosticEvent.Level.WARN,
                    "mqtt", event, "retry_scheduled").reconnect(delayMillis));
            retryDelay = retryDelay.multipliedBy(2).compareTo(MAX_RETRY) > 0 ? MAX_RETRY : retryDelay.multipliedBy(2);
        }
        reschedule();
    }

    private void evaluate(long now) {
        if (connection != ConnectionState.CONNECTED || inFlight != null) return;
        if (publicationRetry <= now) {
            publicationRetry = NEVER;
            if (motion) attempt(MessageKind.MOTION, PublicationPurpose.RETRY, now);
            else if (config.mode() == SimulatorMode.ENVELOPE) attempt(MessageKind.HEARTBEAT, PublicationPurpose.RETRY, now);
            return;
        }
        if (pendingMotionChange && motion) {
            pendingMotionChange = false;
            attempt(MessageKind.MOTION, PublicationPurpose.MOTION_CHANGE, now);
            return;
        }
        if (motion && nextMotionRefresh <= now) {
            nextMotionRefresh = add(now, config.motionRefresh());
            attempt(MessageKind.MOTION, PublicationPurpose.MOTION_REFRESH, now);
            return;
        }
        if (config.mode() == SimulatorMode.ENVELOPE && nextLiveness <= now) {
            attempt(motion ? MessageKind.MOTION : MessageKind.HEARTBEAT, PublicationPurpose.LIVENESS, now);
        }
    }

    private void attempt(MessageKind kind, PublicationPurpose purpose, long now) {
        if (connection != ConnectionState.CONNECTED || inFlight != null) return;
        PublicationRequest request = formatter.create(kind, purpose);
        long attemptSequence = ++sequence;
        long token = generation;
        inFlight = new InFlight(token, attemptSequence, request);
        try {
            session.publish(request, new MqttSession.PublicationListener() {
                @Override public void onPubAck() { pubAck(token, attemptSequence); }
                @Override public void onFailure(Throwable error) { publicationFailure(token, attemptSequence, error); }
            });
            queuedPublications++;
            publicationRetry = NEVER;
            diagnostics.emit(new DiagnosticEvent(token, DiagnosticEvent.Level.DEBUG,
                    "mqtt", "publication_queued", kind, purpose, "queued", null,
                    request, null, purpose == PublicationPurpose.MOTION_REFRESH || purpose == PublicationPurpose.LIVENESS));
        } catch (Exception error) {
            inFlight = null;
            publicationRetry = add(now, INITIAL_RETRY);
            diagnostics.emit(new DiagnosticEvent(token, DiagnosticEvent.Level.WARN,
                    "mqtt", "publication_queue_rejected", kind, purpose, "failed", safeMessage(error),
                    request, INITIAL_RETRY.toMillis(), false));
        }
    }

    private synchronized void pubAck(long token, long attemptSequence) {
        if (!matches(token, attemptSequence)) return;
        PublicationRequest request = inFlight.request();
        inFlight = null;
        acknowledgedPublications++;
        if (config.mode() == SimulatorMode.ENVELOPE) nextLiveness = add(clock.nowNanos(), config.liveness());
        diagnostics.emit(new DiagnosticEvent(token, DiagnosticEvent.Level.DEBUG,
                "mqtt", "broker_puback", request.kind(), request.purpose(), "acknowledged", null,
                request, null, request.purpose() == PublicationPurpose.MOTION_REFRESH
                || request.purpose() == PublicationPurpose.LIVENESS));
        evaluate(clock.nowNanos());
        reschedule();
    }

    private synchronized void publicationFailure(long token, long attemptSequence, Throwable error) {
        if (!matches(token, attemptSequence)) return;
        PublicationRequest request = inFlight.request();
        inFlight = null;
        diagnostics.emit(new DiagnosticEvent(token, DiagnosticEvent.Level.WARN,
                "mqtt", "broker_ack_failed", request.kind(), request.purpose(), "failed", safeMessage(error),
                request, null, false));
        invalidateSession("broker_ack_failed", true);
    }

    private boolean matches(long token, long attemptSequence) {
        return connection == ConnectionState.CONNECTED && inFlight != null
                && token == generation && inFlight.generation() == token && inFlight.sequence() == attemptSequence;
    }

    private void reschedule() {
        timerRevision++;
        if (timer != null) timer.cancel();
        timer = null;
        if (connection == ConnectionState.CLOSED) return;
        long deadline = NEVER;
        if (connection == ConnectionState.DISCONNECTED && connectionDesired) deadline = connectionRetry;
        if (connection == ConnectionState.CONNECTED && inFlight == null) {
            deadline = min(deadline, publicationRetry);
            if (pendingMotionChange && motion) deadline = min(deadline, clock.nowNanos());
            if (motion) deadline = min(deadline, nextMotionRefresh);
            if (config.mode() == SimulatorMode.ENVELOPE) deadline = min(deadline, nextLiveness);
        }
        if (deadline == NEVER) return;
        long revision = timerRevision;
        Duration delay = Duration.ofNanos(Math.max(0, deadline - clock.nowNanos()));
        timer = scheduler.schedule(delay, () -> timerFired(revision));
    }

    private synchronized void timerFired(long revision) {
        if (revision != timerRevision || connection == ConnectionState.CLOSED) return;
        timer = null;
        long now = clock.nowNanos();
        if (connection == ConnectionState.DISCONNECTED && connectionDesired && connectionRetry <= now) {
            connectionRetry = NEVER;
            connectNow();
        } else {
            evaluate(now);
        }
        reschedule();
    }

    private void clearSessionDeadlines() {
        inFlight = null;
        nextMotionRefresh = NEVER;
        nextLiveness = NEVER;
        publicationRetry = NEVER;
        connectionRetry = NEVER;
    }

    private void closeSession() {
        MqttSession old = session;
        session = null;
        if (old != null) old.close();
    }

    private static long add(long now, Duration duration) {
        try { return Math.addExact(now, duration.toNanos()); }
        catch (ArithmeticException e) { return NEVER; }
    }

    private static long min(long a, long b) { return Math.min(a, b); }
    private static String safeMessage(Throwable error) {
        String message = error == null ? null : error.getMessage();
        return message == null || message.isBlank() ? "transport_failure" : message;
    }

    private void ensureOpen() {
        if (connection == ConnectionState.CLOSED) throw new IllegalStateException("controller is closed");
    }

    @Override
    public synchronized void close() {
        if (connection == ConnectionState.CLOSED) return;
        connectionDesired = false;
        connection = ConnectionState.CLOSED;
        closeSession();
        clearSessionDeadlines();
        if (timer != null) timer.cancel();
        timer = null;
        scheduler.close();
        diagnostics.emit(DiagnosticEvent.of(generation, DiagnosticEvent.Level.INFO,
                "system", "shutdown", "clean"));
    }
}
