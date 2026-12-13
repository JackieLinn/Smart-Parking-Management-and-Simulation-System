/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * A paused-by-default simulation clock that can run at a scaled real-time rate.
 */
public class SimulationClock {
    private Instant anchor;
    private final LongSupplier monotonicNanos;
    private long realAnchor;
    private int timeScale;
    private boolean running;

    public SimulationClock(Instant start, int timeScale) {
        this(start, timeScale, System::nanoTime);
    }

    SimulationClock(Instant start, int timeScale, LongSupplier monotonicNanos) {
        this.anchor = Objects.requireNonNull(start);
        this.monotonicNanos = Objects.requireNonNull(monotonicNanos);
        validateScale(timeScale);
        this.timeScale = timeScale;
    }

    /**
     * Loads the default rate in simulated seconds per real second.
     *
     * @param start the instant at which simulated time starts
     * @return a paused clock initialized at the specified instant and default rate
     */
    public static SimulationClock configured(Instant start) {
        return new SimulationClock(start, TrafficSettings.positiveInt(TrafficSettings.readBundledProperties(),
                "timeScale"));
    }

    public synchronized Instant instant() {
        return running ? at(monotonicNanos.getAsLong()) : anchor;
    }

    public synchronized void start() {
        if (!running) {
            realAnchor = monotonicNanos.getAsLong();
            running = true;
        }
    }

    public synchronized void pause() {
        anchor = instant();
        running = false;
    }

    public synchronized void setTimeScale(int scale) {
        validateScale(scale);
        if (running) {
            long now = monotonicNanos.getAsLong();
            anchor = at(now);
            realAnchor = now;
        }
        timeScale = scale;
    }

    public synchronized int timeScale() {
        return timeScale;
    }

    /**
     * Resets a paused clock before a new traffic run.
     *
     * @param start the instant at which simulated time starts
     * @throws IllegalStateException if the clock is running
     */
    public synchronized void reset(Instant start) {
        if (running) {
            throw new IllegalStateException("Cannot reset a running simulation clock");
        }
        anchor = Objects.requireNonNull(start);
        realAnchor = 0;
    }

    public synchronized Instant advanceBy(Duration elapsed) {
        if (running) {
            throw new IllegalStateException("Manual advancement requires a paused clock");
        }
        if (elapsed.isNegative()) {
            throw new IllegalArgumentException("Cannot advance the clock by a negative duration");
        }
        anchor = anchor.plus(elapsed);
        return anchor;
    }

    private Instant at(long now) {
        return anchor.plus(Duration.ofNanos(now - realAnchor).multipliedBy(timeScale));
    }

    private static void validateScale(int scale) {
        if (scale <= 0) {
            throw new IllegalArgumentException("Time scale must be positive");
        }
    }
}
