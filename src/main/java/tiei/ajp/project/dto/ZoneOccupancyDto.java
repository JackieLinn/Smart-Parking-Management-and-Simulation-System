/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.util.Objects;

/**
 * Current actual occupancy of a configured zone.
 */
public class ZoneOccupancyDto {
    private final String zoneCode;
    private final int occupiedSpaces;
    private final int capacity;
    private final double occupancyPercent;
    private final boolean warningActive;
    private final boolean allocationPaused;

    public ZoneOccupancyDto(String zoneCode, int occupiedSpaces, int capacity, double occupancyPercent,
                            boolean warningActive, boolean allocationPaused) {
        this.zoneCode = zoneCode;
        this.occupiedSpaces = occupiedSpaces;
        this.capacity = capacity;
        this.occupancyPercent = occupancyPercent;
        this.warningActive = warningActive;
        this.allocationPaused = allocationPaused;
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
        return occupancyPercent;
    }

    public boolean warningActive() {
        return warningActive;
    }

    public boolean allocationPaused() {
        return allocationPaused;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ZoneOccupancyDto that)) return false;
        return occupiedSpaces == that.occupiedSpaces && capacity == that.capacity
                && Double.compare(occupancyPercent, that.occupancyPercent) == 0
                && warningActive == that.warningActive && allocationPaused == that.allocationPaused
                && Objects.equals(zoneCode, that.zoneCode);
    }

    @Override
    public int hashCode() {
        return Objects.hash(zoneCode, occupiedSpaces, capacity, occupancyPercent, warningActive, allocationPaused);
    }

    @Override
    public String toString() {
        return "ZoneOccupancyDto[zoneCode=" + zoneCode + ", occupiedSpaces=" + occupiedSpaces
                + ", capacity=" + capacity + ", occupancyPercent=" + occupancyPercent
                + ", warningActive=" + warningActive + ", allocationPaused=" + allocationPaused + "]";
    }
}
