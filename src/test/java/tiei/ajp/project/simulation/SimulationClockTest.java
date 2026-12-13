/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Checks how the simulation clock handles elapsed time and playback scale.
 */
public class SimulationClockTest {
    private static final Instant START = Instant.parse("2027-01-28T00:00:00Z");

    @Test
    void clockStartsPausedAtOneSimulatedHourPerRealSecond() {
        SimulationClock clock = new SimulationClock(START, 3600);
        assertEquals(3600, clock.timeScale());
        assertEquals(START, clock.instant());
        assertEquals(START.plusSeconds(4200), clock.advanceBy(Duration.ofMinutes(70)));
    }

    @Test
    void advancesByTheConfiguredRateAndChangesSpeedWithoutJumping() {
        AtomicLong time = new AtomicLong();
        SimulationClock clock = new SimulationClock(START, 60, time::get);
        clock.start();
        time.addAndGet(1_000_000_000L);
        assertEquals(START.plusSeconds(60), clock.instant());
        clock.setTimeScale(3600);
        assertEquals(START.plusSeconds(60), clock.instant());
        time.addAndGet(2_000_000_000L);
        assertEquals(START.plusSeconds(7260), clock.instant());
        assertThrows(IllegalStateException.class, () -> clock.advanceBy(Duration.ofSeconds(1)));
        clock.pause();
        time.addAndGet(1_000_000_000L);
        assertEquals(START.plusSeconds(7260), clock.instant());
        assertEquals(START.plusSeconds(7320), clock.advanceBy(Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class, () -> clock.setTimeScale(0));
    }
}
