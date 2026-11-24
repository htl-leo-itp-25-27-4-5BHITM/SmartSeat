package at.htl.smartseat.simulator;

import java.util.List;

public final class CompositeDiagnostics implements Diagnostics {
    private final List<Diagnostics> delegates;
    public CompositeDiagnostics(List<Diagnostics> delegates) { this.delegates = List.copyOf(delegates); }
    @Override public void emit(DiagnosticEvent event) { delegates.forEach(d -> d.emit(event)); }
    @Override public void close() throws Exception {
        Exception first = null;
        for (Diagnostics delegate : delegates) {
            try { delegate.close(); } catch (Exception e) { if (first == null) first = e; }
        }
        if (first != null) throw first;
    }
}
