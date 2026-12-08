/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Properties;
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
     */
    public static SimulationClock configured(Instant start) {
        Properties settings = new Properties();
        try (var input = SimulationClock.class.getResourceAsStream("/simulation.properties")) {
            if (input == null) {
                throw new IOException("Missing simulation.properties");
            }
            settings.load(input);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        String scale = settings.getProperty("timeScale");
        try {
            return new SimulationClock(start, Integer.parseInt(scale == null ? "" : scale.strip()));
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("simulation.properties timeScale must be a positive integer", error);
        }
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
