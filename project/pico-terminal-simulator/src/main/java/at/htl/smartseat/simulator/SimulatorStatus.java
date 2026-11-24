package at.htl.smartseat.simulator;

public record SimulatorStatus(
        String runId,
        long session,
        String connection,
        boolean connectionDesired,
        boolean motion,
        String inFlight,
        long acknowledgedPublications,
        long queuedPublications,
        long successfulSessions) {

    public String render() {
        return "run=" + runId + " session=" + session + " connection=" + connection
                + " desired=" + connectionDesired + " motion=" + (motion ? "on" : "off")
                + " in_flight=" + inFlight + " queued=" + queuedPublications
                + " puback=" + acknowledgedPublications + " connected_sessions=" + successfulSessions;
    }
}
