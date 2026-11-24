package at.htl.smartseat.simulator;

public record DiagnosticEvent(
        long session,
        Level level,
        String component,
        String event,
        MessageKind messageKind,
        PublicationPurpose purpose,
        String result,
        String detail,
        PublicationRequest publication,
        Long reconnectDelayMillis,
        boolean routineSuccess) {

    public enum Level { INFO, DEBUG, WARN, ERROR }

    public static DiagnosticEvent of(long session, Level level, String component, String event, String result) {
        return new DiagnosticEvent(session, level, component, event, null, null, result,
                null, null, null, false);
    }

    public DiagnosticEvent publication(PublicationRequest request) {
        return new DiagnosticEvent(session, level, component, event, request.kind(), request.purpose(), result,
                detail, request, reconnectDelayMillis, routineSuccess);
    }

    public DiagnosticEvent detail(String value) {
        return new DiagnosticEvent(session, level, component, event, messageKind, purpose, result,
                value, publication, reconnectDelayMillis, routineSuccess);
    }

    public DiagnosticEvent reconnect(long millis) {
        return new DiagnosticEvent(session, level, component, event, messageKind, purpose, result,
                detail, publication, millis, routineSuccess);
    }

    public DiagnosticEvent routine() {
        return new DiagnosticEvent(session, level, component, event, messageKind, purpose, result,
                detail, publication, reconnectDelayMillis, true);
    }
}
