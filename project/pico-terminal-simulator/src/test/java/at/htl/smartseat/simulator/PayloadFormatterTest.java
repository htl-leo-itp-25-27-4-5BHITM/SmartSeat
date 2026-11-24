package at.htl.smartseat.simulator;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class PayloadFormatterTest {
    @Test
    void emitsExactEnvelopeAndMetadata() {
        PayloadFormatter formatter = new PayloadFormatter("42", SimulatorMode.ENVELOPE);
        PublicationRequest motion = formatter.create(MessageKind.MOTION, PublicationPurpose.MOTION_CHANGE);
        PublicationRequest heartbeat = formatter.create(MessageKind.HEARTBEAT, PublicationPurpose.LIVENESS);
        assertArrayEquals("{\"messageType\":\"motion\",\"data\":{\"id\":\"42\",\"motion\":true}}"
                .getBytes(StandardCharsets.UTF_8), motion.payload());
        assertArrayEquals("{\"messageType\":\"heartbeat\",\"data\":{\"id\":\"42\"}}"
                .getBytes(StandardCharsets.UTF_8), heartbeat.payload());
        assertEquals("pico-data", motion.topic());
        assertEquals(1, motion.qos());
        assertFalse(motion.retain());
    }

    @Test
    void legacyHasOnlyExactFlatMotion() {
        PayloadFormatter formatter = new PayloadFormatter("8", SimulatorMode.LEGACY);
        assertEquals("{\"id\":\"8\",\"motion\":true}",
                formatter.create(MessageKind.MOTION, PublicationPurpose.MOTION_REFRESH).payloadText());
        assertThrows(IllegalArgumentException.class,
                () -> formatter.create(MessageKind.HEARTBEAT, PublicationPurpose.LIVENESS));
    }

    @Test
    void transportMetadataIsNotConfigurable() {
        ConfigurationResolver resolver = new ConfigurationResolver();
        assertThrows(ConfigurationException.class, () -> resolver.resolve(
                new String[]{"--broker-host", "localhost", "--seat-id", "1", "--topic", "other"},
                java.util.Map.of(), new java.io.PrintWriter(new java.io.StringWriter()),
                new java.io.PrintWriter(new java.io.StringWriter())));
    }
}
