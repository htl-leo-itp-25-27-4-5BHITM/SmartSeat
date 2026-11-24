package at.htl.smartseat.simulator;

@FunctionalInterface
public interface MonotonicClock {
    long nowNanos();

    static MonotonicClock system() { return System::nanoTime; }
}
