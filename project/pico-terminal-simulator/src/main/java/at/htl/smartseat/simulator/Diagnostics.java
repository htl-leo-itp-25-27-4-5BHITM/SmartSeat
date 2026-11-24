package at.htl.smartseat.simulator;

public interface Diagnostics extends AutoCloseable {
    void emit(DiagnosticEvent event);
    @Override default void close() throws Exception {}

    static Diagnostics none() { return event -> {}; }
}
