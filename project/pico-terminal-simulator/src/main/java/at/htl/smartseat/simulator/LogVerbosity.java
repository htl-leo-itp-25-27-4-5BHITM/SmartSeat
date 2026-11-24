package at.htl.smartseat.simulator;

public enum LogVerbosity {
    INFO, DEBUG;

    static LogVerbosity parse(String value) {
        try {
            return value == null ? INFO : valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new ConfigurationException("log level must be info or debug");
        }
    }
}
