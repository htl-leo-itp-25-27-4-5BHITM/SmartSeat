package at.htl.smartseat.simulator;

import org.eclipse.paho.client.mqttv3.DisconnectedBufferOptions;
import org.eclipse.paho.client.mqttv3.IMqttActionListener;
import org.eclipse.paho.client.mqttv3.IMqttToken;
import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class PahoMqttSessionFactory implements MqttSessionFactory {
    @Override
    public MqttSession create(String runId, long generation, SimulatorConfig config, Listener listener) throws Exception {
        String clientId = clientId(runId, generation);
        String uri = "tcp://" + config.brokerHost() + ":" + config.brokerPort();
        return new Session(new MqttAsyncClient(uri, clientId, new MemoryPersistence()), config.secrets(), listener);
    }

    static String clientId(String runId, long generation) {
        String safeRun = runId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (safeRun.length() > 12) safeRun = safeRun.substring(0, 12);
        return "smartseat-" + safeRun + "-s" + generation + "-"
                + UUID.randomUUID().toString().substring(0, 8);
    }

    private static final class Session implements MqttSession {
        private final MqttAsyncClient client;
        private final MqttConnectOptions options = new MqttConnectOptions();
        private final Listener listener;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Session(MqttAsyncClient client, SecretConfig secrets, Listener listener) {
            this.client = client;
            this.listener = listener;
            options.setCleanSession(true);
            options.setAutomaticReconnect(false);
            options.setMaxInflight(1);
            String username = secrets.usernameValue();
            char[] password = secrets.passwordValue();
            if (username != null) options.setUserName(username);
            if (password != null) options.setPassword(password);
            DisconnectedBufferOptions buffer = new DisconnectedBufferOptions();
            buffer.setBufferEnabled(false);
            client.setBufferOpts(buffer);
            client.setCallback(new MqttCallback() {
                @Override public void connectionLost(Throwable cause) {
                    if (!closed.get()) listener.onConnectionLost(cause);
                }
                @Override public void messageArrived(String topic, MqttMessage message) {}
                @Override public void deliveryComplete(org.eclipse.paho.client.mqttv3.IMqttDeliveryToken token) {}
            });
        }

        @Override
        public void connect() throws Exception {
            if (closed.get()) throw new IllegalStateException("session is closed");
            client.connect(options, null, new IMqttActionListener() {
                @Override public void onSuccess(IMqttToken token) {
                    if (!closed.get()) listener.onConnected();
                }
                @Override public void onFailure(IMqttToken token, Throwable exception) {
                    if (!closed.get()) listener.onConnectFailure(exception);
                }
            });
        }

        @Override
        public void publish(PublicationRequest request, PublicationListener publicationListener) throws Exception {
            if (closed.get()) throw new IllegalStateException("session is closed");
            MqttMessage message = new MqttMessage(request.payload());
            message.setQos(PublicationRequest.QOS);
            message.setRetained(PublicationRequest.RETAIN);
            client.publish(PublicationRequest.TOPIC, message, null, new IMqttActionListener() {
                @Override public void onSuccess(IMqttToken token) {
                    if (!closed.get()) publicationListener.onPubAck();
                }
                @Override public void onFailure(IMqttToken token, Throwable exception) {
                    if (!closed.get()) publicationListener.onFailure(exception);
                }
            });
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) return;
            try {
                if (client.isConnected()) client.disconnectForcibly(1_000, 1_000, false);
            } catch (Exception ignored) {
                // The disposable session is closed regardless of transport state.
            }
            try { client.close(true); } catch (Exception ignored) {}
        }
    }
}
