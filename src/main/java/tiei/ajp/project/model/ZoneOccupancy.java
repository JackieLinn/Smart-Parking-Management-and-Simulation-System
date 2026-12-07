/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.util.Objects;

/**
 * Reports the current actual occupancy and threshold state of one parking zone.
 */
public record ZoneOccupancy(String zoneCode, int occupiedSpaces, int capacity) {
    private static final int WARNING_PERCENT = 80;
    private static final int ALLOCATION_PAUSE_PERCENT = 90;

    public ZoneOccupancy {
        zoneCode = Objects.requireNonNull(zoneCode, "Zone code is required");
        if (zoneCode.isBlank() || capacity <= 0 || occupiedSpaces < 0 || occupiedSpaces > capacity) {
            throw new IllegalArgumentException("Invalid zone occupancy counts");
        }
    }

    /**
     * Provides the actual occupancy as a percentage of configured capacity.
     *
     * @return the occupancy percentage from 0 to 100
     */
    public double occupancyPercent() {
        return 100.0 * occupiedSpaces / capacity;
    }

    /**
     * Reports whether the zone has reached the warning threshold.
     *
     * @return whether occupancy is at least 80 percent
     */
    public boolean warningActive() {
        return (long) occupiedSpaces * 100 >= (long) capacity * WARNING_PERCENT;
    }

    /**
     * Reports whether new assignments to this zone must be paused.
     *
     * @return whether occupancy is at least 90 percent
     */
    public boolean allocationPaused() {
        return (long) occupiedSpaces * 100 >= (long) capacity * ALLOCATION_PAUSE_PERCENT;
    }
}
