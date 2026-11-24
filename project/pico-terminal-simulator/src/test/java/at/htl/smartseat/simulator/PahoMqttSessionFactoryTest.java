package at.htl.smartseat.simulator;

import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class PahoMqttSessionFactoryTest {
    @Test
    void sessionsUseFreshIdentityCleanSessionNoReconnectAndOneInflight() throws Exception {
        SimulatorConfig config = new SimulatorConfig("localhost", 1883, "1", Duration.ofSeconds(5),
                Duration.ofSeconds(10), SimulatorMode.ENVELOPE, LogVerbosity.INFO,
                null, null, new SecretConfig(null, null));
        PahoMqttSessionFactory factory = new PahoMqttSessionFactory();
        MqttSession first = factory.create("run", 1, config, listener());
        MqttSession second = factory.create("run", 2, config, listener());
        try {
            MqttAsyncClient firstClient = field(first, "client", MqttAsyncClient.class);
            MqttAsyncClient secondClient = field(second, "client", MqttAsyncClient.class);
            MqttConnectOptions options = field(first, "options", MqttConnectOptions.class);
            assertNotEquals(firstClient.getClientId(), secondClient.getClientId());
            assertTrue(options.isCleanSession());
            assertFalse(options.isAutomaticReconnect());
            assertEquals(1, options.getMaxInflight());
            assertEquals(0, firstClient.getBufferedMessageCount());
        } finally {
            first.close();
            second.close();
        }
        assertThrows(IllegalStateException.class, first::connect);
    }

    private static MqttSessionFactory.Listener listener() {
        return new MqttSessionFactory.Listener() {
            @Override public void onConnected() {}
            @Override public void onConnectFailure(Throwable error) {}
            @Override public void onConnectionLost(Throwable error) {}
        };
    }

    private static <T> T field(Object instance, String name, Class<T> type) throws Exception {
        Field field = instance.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return type.cast(field.get(instance));
    }
}
