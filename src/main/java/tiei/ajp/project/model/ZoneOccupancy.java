/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.util.Objects;

/**
 * Current actual occupancy and threshold state of one parking zone.
 */
public class ZoneOccupancy {
    private static final int WARNING_PERCENT = 80;
    private static final int ALLOCATION_PAUSE_PERCENT = 90;
    private final String zoneCode;
    private final int occupiedSpaces;
    private final int capacity;

    public ZoneOccupancy(String zoneCode, int occupiedSpaces, int capacity) {
        this.zoneCode = Objects.requireNonNull(zoneCode, "Zone code is required");
        if (this.zoneCode.isBlank() || capacity <= 0 || occupiedSpaces < 0 || occupiedSpaces > capacity) {
            throw new IllegalArgumentException("Invalid zone occupancy counts");
        }
        this.occupiedSpaces = occupiedSpaces;
        this.capacity = capacity;
    }

    public String zoneCode() {
        return zoneCode;
    }

    public int occupiedSpaces() {
        return occupiedSpaces;
    }

    public int capacity() {
        return capacity;
    }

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

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ZoneOccupancy that)) return false;
        return occupiedSpaces == that.occupiedSpaces && capacity == that.capacity
                && Objects.equals(zoneCode, that.zoneCode);
    }

    @Override
    public int hashCode() {
        return Objects.hash(zoneCode, occupiedSpaces, capacity);
    }

    @Override
    public String toString() {
        return "ZoneOccupancy[zoneCode=" + zoneCode + ", occupiedSpaces=" + occupiedSpaces
                + ", capacity=" + capacity + "]";
    }
}
