package at.htl.smartseat.simulator;

public enum SimulatorMode {
    ENVELOPE, LEGACY;

    static SimulatorMode parse(String value) {
        try {
            return value == null ? ENVELOPE : valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new ConfigurationException("mode must be envelope or legacy");
        }
    }
}
