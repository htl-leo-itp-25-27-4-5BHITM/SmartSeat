package at.htl.smartseat.simulator;

import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class PahoBrokerIT {
    private record Received(String topic, byte[] payload, int qos, boolean retained) {
        String text() { return new String(payload, java.nio.charset.StandardCharsets.UTF_8); }
    }

    @Test
    void realBrokerContractCadenceReconnectNoReplayAndMixedRollout() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("smartseat.it.enabled"),
                "run with -Pbroker-it and SMARTSEAT_SIM_IT_* broker configuration");
        Map<String, String> env = System.getenv();
        String host = env.getOrDefault("SMARTSEAT_SIM_IT_HOST", "127.0.0.1");
        int port = Integer.parseInt(env.getOrDefault("SMARTSEAT_SIM_IT_PORT", "18883"));
        String username = env.get("SMARTSEAT_SIM_IT_USERNAME");
        String password = env.get("SMARTSEAT_SIM_IT_PASSWORD");
        List<Received> received = Collections.synchronizedList(new ArrayList<>());
        MqttAsyncClient subscriber = new MqttAsyncClient("tcp://" + host + ":" + port,
                "smartseat-it-sub-" + UUID.randomUUID(), new MemoryPersistence());
        MqttConnectOptions subscriberOptions = options(username, password);
        subscriber.setCallback(new org.eclipse.paho.client.mqttv3.MqttCallback() {
            @Override public void connectionLost(Throwable cause) {}
            @Override public void deliveryComplete(org.eclipse.paho.client.mqttv3.IMqttDeliveryToken token) {}
            @Override public void messageArrived(String topic, MqttMessage message) {
                received.add(new Received(topic, message.getPayload().clone(), message.getQos(), message.isRetained()));
            }
        });
        subscriber.connect(subscriberOptions).waitForCompletion(5_000);
        subscriber.subscribe(PublicationRequest.TOPIC, PublicationRequest.QOS).waitForCompletion(5_000);

        List<DiagnosticEvent> events = Collections.synchronizedList(new ArrayList<>());
        SimulatorConfig envelopeConfig = integrationConfig(host, port, "701", SimulatorMode.ENVELOPE, username, password);
        try (SimulatorController envelope = new SimulatorController("broker-it-envelope", envelopeConfig,
                MonotonicClock.system(), new ExecutorControllerScheduler(), new PahoMqttSessionFactory(), events::add)) {
            envelope.start();
            await(() -> envelope.status().connection().equals("connected"), Duration.ofSeconds(5));
            await(() -> received.size() >= 1, Duration.ofSeconds(5));
            assertMessage(received.getFirst(), "{\"messageType\":\"heartbeat\",\"data\":{\"id\":\"701\"}}");
            await(() -> envelope.status().acknowledgedPublications() >= 1, Duration.ofSeconds(5));
            assertQueueBeforeAck(events);

            envelope.motion(true);
            await(() -> containsText(received, "\"motion\":true"), Duration.ofSeconds(5));
            int afterMotion = received.size();
            await(() -> received.size() > afterMotion, Duration.ofSeconds(3));
            assertTrue(allFromContain(received, afterMotion, "\"messageType\":\"motion\""),
                    "active refresh suppresses heartbeat and wins shared deadlines");

            envelope.disconnect();
            envelope.motion(false);
            envelope.motion(true);
            envelope.motion(false);
            int beforeReconnect = received.size();
            Thread.sleep(400);
            assertEquals(beforeReconnect, received.size(), "offline motion is not buffered");
            envelope.reconnect();
            await(() -> received.size() > beforeReconnect, Duration.ofSeconds(5));
            assertMessage(received.get(beforeReconnect),
                    "{\"messageType\":\"heartbeat\",\"data\":{\"id\":\"701\"}}");
        }

        SimulatorConfig legacyConfig = integrationConfig(host, port, "702", SimulatorMode.LEGACY, username, password);
        int beforeLegacy = received.size();
        try (SimulatorController legacy = new SimulatorController("broker-it-legacy", legacyConfig,
                MonotonicClock.system(), new ExecutorControllerScheduler(), new PahoMqttSessionFactory(), Diagnostics.none())) {
            legacy.start();
            await(() -> legacy.status().connection().equals("connected"), Duration.ofSeconds(5));
            Thread.sleep(300);
            assertEquals(beforeLegacy, received.size(), "inactive legacy connection emits nothing");
            legacy.motion(true);
            await(() -> received.size() > beforeLegacy, Duration.ofSeconds(5));
            assertMessage(received.get(beforeLegacy), "{\"id\":\"702\",\"motion\":true}");
        }

        // A real broker receives the first motion, but the proxy deliberately withholds its PUBACK.
        // The controller must keep it unresolved, dispose that session, and publish fresh current
        // state exactly once after recovery instead of replaying a stored Paho packet.
        try (PubAckDroppingProxy proxy = new PubAckDroppingProxy(host, port)) {
            SimulatorConfig unresolvedConfig = new SimulatorConfig("127.0.0.1", proxy.port(), "703",
                    Duration.ofSeconds(5), Duration.ofSeconds(10), SimulatorMode.ENVELOPE,
                    LogVerbosity.DEBUG, null, null, new SecretConfig(username, password));
            try (SimulatorController unresolved = new SimulatorController("broker-it-unresolved", unresolvedConfig,
                    MonotonicClock.system(), new ExecutorControllerScheduler(), new PahoMqttSessionFactory(), Diagnostics.none())) {
                unresolved.start();
                await(() -> unresolved.status().connection().equals("connected"), Duration.ofSeconds(5));
                await(() -> unresolved.status().acknowledgedPublications() >= 1, Duration.ofSeconds(5));
                long acknowledgedBefore = unresolved.status().acknowledgedPublications();
                int beforeUnresolved = countMotion(received, "703");
                proxy.setDropPubAck(true);
                unresolved.motion(true);
                await(() -> countMotion(received, "703") == beforeUnresolved + 1, Duration.ofSeconds(5));
                Thread.sleep(300);
                assertEquals(acknowledgedBefore, unresolved.status().acknowledgedPublications(),
                        "local queue acceptance must not count as PUBACK");
                proxy.setDropPubAck(false);
                proxy.disconnectClient();
                await(() -> unresolved.status().successfulSessions() >= 2, Duration.ofSeconds(8));
                await(() -> unresolved.status().acknowledgedPublications() == acknowledgedBefore + 1,
                        Duration.ofSeconds(5));
                await(() -> countMotion(received, "703") == beforeUnresolved + 2, Duration.ofSeconds(5));
                Thread.sleep(400);
                assertEquals(beforeUnresolved + 2, countMotion(received, "703"),
                        "unresolved old-session motion must not be replayed in addition to current state");
            }
        }

        synchronized (received) {
            assertTrue(received.stream().allMatch(message -> message.topic().equals("pico-data")));
        }
        subscriber.disconnectForcibly(1_000, 1_000, false);
        subscriber.close(true);
    }

    private static SimulatorConfig integrationConfig(String host, int port, String seatId,
                                                     SimulatorMode mode, String username, String password) {
        return new SimulatorConfig(host, port, seatId, Duration.ofMillis(250), Duration.ofMillis(250),
                mode, LogVerbosity.DEBUG, null, null, new SecretConfig(username, password));
    }

    private static MqttConnectOptions options(String username, String password) {
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setAutomaticReconnect(false);
        if (username != null) options.setUserName(username);
        if (password != null) options.setPassword(password.toCharArray());
        return options;
    }

    private static void assertMessage(Received message, String payload) {
        assertEquals("pico-data", message.topic());
        assertEquals(1, message.qos());
        assertFalse(message.retained());
        assertArrayEquals(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8), message.payload());
    }

    private static void assertQueueBeforeAck(List<DiagnosticEvent> events) {
        int queued = -1;
        int puback = -1;
        synchronized (events) {
            for (int i = 0; i < events.size(); i++) {
                if (events.get(i).event().equals("publication_queued") && queued < 0) queued = i;
                if (events.get(i).event().equals("broker_puback") && puback < 0) puback = i;
            }
        }
        assertTrue(queued >= 0 && puback > queued, "local queue acceptance must precede broker PUBACK");
    }

    private static int countMotion(List<Received> received, String seatId) {
        synchronized (received) {
            return (int) received.stream().filter(message -> message.text().contains("\"id\":\"" + seatId + "\"")
                    && message.text().contains("\"motion\":true")).count();
        }
    }

    private static boolean containsText(List<Received> received, String fragment) {
        synchronized (received) {
            return received.stream().anyMatch(message -> message.text().contains(fragment));
        }
    }

    private static boolean allFromContain(List<Received> received, int start, String fragment) {
        synchronized (received) {
            return received.subList(start, received.size()).stream()
                    .allMatch(message -> message.text().contains(fragment));
        }
    }

    private static void await(BooleanSupplier condition, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(20);
        assertTrue(condition.getAsBoolean(), "condition did not become true within " + timeout);
    }

    /** Minimal transparent MQTT proxy that can discard broker-to-client PUBACK packets. */
    private static final class PubAckDroppingProxy implements AutoCloseable {
        private final String targetHost;
        private final int targetPort;
        private final ServerSocket server;
        private final AtomicBoolean running = new AtomicBoolean(true);
        private final AtomicBoolean dropPubAck = new AtomicBoolean();
        private volatile Socket client;
        private volatile Socket broker;

        PubAckDroppingProxy(String targetHost, int targetPort) throws IOException {
            this.targetHost = targetHost;
            this.targetPort = targetPort;
            this.server = new ServerSocket(0, 10, java.net.InetAddress.getLoopbackAddress());
            Thread.ofPlatform().daemon().name("mqtt-test-proxy-accept").start(this::acceptLoop);
        }

        int port() { return server.getLocalPort(); }
        void setDropPubAck(boolean value) { dropPubAck.set(value); }

        void disconnectClient() {
            closeSocket(client);
            closeSocket(broker);
        }

        private void acceptLoop() {
            while (running.get()) {
                try {
                    Socket accepted = server.accept();
                    Socket upstream = new Socket(targetHost, targetPort);
                    client = accepted;
                    broker = upstream;
                    Thread.ofPlatform().daemon().name("mqtt-test-proxy-up").start(
                            () -> copy(accepted, upstream));
                    Thread.ofPlatform().daemon().name("mqtt-test-proxy-down").start(
                            () -> copyPackets(upstream, accepted));
                } catch (IOException ignored) {
                    if (!running.get()) return;
                }
            }
        }

        private static void copy(Socket source, Socket destination) {
            try (InputStream input = source.getInputStream(); OutputStream output = destination.getOutputStream()) {
                input.transferTo(output);
            } catch (IOException ignored) {
            } finally {
                closeSocket(source);
                closeSocket(destination);
            }
        }

        private void copyPackets(Socket source, Socket destination) {
            try (InputStream input = source.getInputStream(); OutputStream output = destination.getOutputStream()) {
                while (running.get()) {
                    byte[] packet = readPacket(input);
                    int packetType = (packet[0] >>> 4) & 0x0f;
                    if (packetType == 4 && dropPubAck.get()) continue;
                    output.write(packet);
                    output.flush();
                }
            } catch (IOException ignored) {
            } finally {
                closeSocket(source);
                closeSocket(destination);
            }
        }

        private static byte[] readPacket(InputStream input) throws IOException {
            int first = input.read();
            if (first < 0) throw new EOFException();
            ByteArrayOutputStream packet = new ByteArrayOutputStream();
            packet.write(first);
            int multiplier = 1;
            int remaining = 0;
            int encoded;
            do {
                encoded = input.read();
                if (encoded < 0) throw new EOFException();
                packet.write(encoded);
                remaining += (encoded & 127) * multiplier;
                multiplier *= 128;
                if (multiplier > 128 * 128 * 128 * 128) throw new IOException("invalid MQTT length");
            } while ((encoded & 128) != 0);
            byte[] body = input.readNBytes(remaining);
            if (body.length != remaining) throw new EOFException();
            packet.write(body);
            return packet.toByteArray();
        }

        private static void closeSocket(Socket socket) {
            if (socket == null) return;
            try { socket.close(); } catch (IOException ignored) {}
        }

        @Override public void close() {
            running.set(false);
            disconnectClient();
            try { server.close(); } catch (IOException ignored) {}
        }
    }
}
