package at.htl.smartseat.simulator;

public interface MqttSession extends AutoCloseable {
    interface PublicationListener {
        void onPubAck();
        void onFailure(Throwable error);
    }

    void connect() throws Exception;
    void publish(PublicationRequest request, PublicationListener listener) throws Exception;
    @Override void close();
}
