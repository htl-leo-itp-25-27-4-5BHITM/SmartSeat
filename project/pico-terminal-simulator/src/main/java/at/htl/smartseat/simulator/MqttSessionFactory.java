package at.htl.smartseat.simulator;

public interface MqttSessionFactory {
    interface Listener {
        void onConnected();
        void onConnectFailure(Throwable error);
        void onConnectionLost(Throwable error);
    }

    MqttSession create(String runId, long generation, SimulatorConfig config, Listener listener) throws Exception;
}
