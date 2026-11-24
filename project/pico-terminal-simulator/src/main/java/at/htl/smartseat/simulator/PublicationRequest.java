package at.htl.smartseat.simulator;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class PublicationRequest {
    public static final String TOPIC = "pico-data";
    public static final int QOS = 1;
    public static final boolean RETAIN = false;

    private final MessageKind kind;
    private final PublicationPurpose purpose;
    private final byte[] payload;

    PublicationRequest(MessageKind kind, PublicationPurpose purpose, byte[] payload) {
        this.kind = kind;
        this.purpose = purpose;
        this.payload = payload.clone();
    }

    public MessageKind kind() { return kind; }
    public PublicationPurpose purpose() { return purpose; }
    public String topic() { return TOPIC; }
    public int qos() { return QOS; }
    public boolean retain() { return RETAIN; }
    public byte[] payload() { return payload.clone(); }
    public String payloadText() { return new String(payload, StandardCharsets.UTF_8); }

    @Override public boolean equals(Object other) {
        return other instanceof PublicationRequest request
                && kind == request.kind && purpose == request.purpose
                && Arrays.equals(payload, request.payload);
    }

    @Override public int hashCode() { return 31 * kind.hashCode() + Arrays.hashCode(payload); }
}
