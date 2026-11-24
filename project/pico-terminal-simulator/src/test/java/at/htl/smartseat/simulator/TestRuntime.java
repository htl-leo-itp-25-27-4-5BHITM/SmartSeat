package at.htl.smartseat.simulator;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

final class TestRuntime implements MonotonicClock, ControllerScheduler {
    private static final class Entry {
        final long deadline;
        final long order;
        final Runnable action;
        boolean cancelled;
        Entry(long deadline, long order, Runnable action) {
            this.deadline = deadline; this.order = order; this.action = action;
        }
    }

    private long now;
    private long order;
    private final PriorityQueue<Entry> entries = new PriorityQueue<>(
            Comparator.comparingLong((Entry entry) -> entry.deadline).thenComparingLong(entry -> entry.order));

    @Override public long nowNanos() { return now; }
    @Override public ScheduledTask schedule(Duration delay, Runnable action) {
        Entry entry = new Entry(now + delay.toNanos(), order++, action);
        entries.add(entry);
        return () -> entry.cancelled = true;
    }

    void advance(Duration duration) {
        long target = now + duration.toNanos();
        while (!entries.isEmpty() && entries.peek().deadline <= target) {
            Entry entry = entries.remove();
            now = entry.deadline;
            if (!entry.cancelled) entry.action.run();
        }
        now = target;
    }

    static final class FakeFactory implements MqttSessionFactory {
        final List<FakeSession> sessions = new ArrayList<>();
        @Override public MqttSession create(String runId, long generation, SimulatorConfig config, Listener listener) {
            FakeSession session = new FakeSession(generation, listener);
            sessions.add(session);
            return session;
        }
        FakeSession latest() { return sessions.getLast(); }
    }

    static final class FakeSession implements MqttSession {
        final long generation;
        final MqttSessionFactory.Listener listener;
        final List<PublicationRequest> publications = new ArrayList<>();
        final List<PublicationListener> callbacks = new ArrayList<>();
        boolean queueRejected;
        boolean closed;
        FakeSession(long generation, MqttSessionFactory.Listener listener) {
            this.generation = generation; this.listener = listener;
        }
        @Override public void connect() {}
        void connected() { listener.onConnected(); }
        void connectionLost() { listener.onConnectionLost(new RuntimeException("lost")); }
        @Override public void publish(PublicationRequest request, PublicationListener listener) {
            if (queueRejected) throw new IllegalStateException("queue rejected");
            publications.add(request); callbacks.add(listener);
        }
        void ackLast() { callbacks.getLast().onPubAck(); }
        void failLast() { callbacks.getLast().onFailure(new RuntimeException("ack failed")); }
        @Override public void close() { closed = true; }
    }
}
