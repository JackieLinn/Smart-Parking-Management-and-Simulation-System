/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.time.Instant;
import java.util.Objects;

/**
 * An 80 percent zone warning period returned to a presentation layer.
 */
public class ZoneOccupancyAlertDto {
    private final String zoneCode;
    private final int occupiedSpaces;
    private final int capacity;
    private final Instant detectedAt;
    private final Instant resolvedAt;

    public ZoneOccupancyAlertDto(String zoneCode, int occupiedSpaces, int capacity,
                                 Instant detectedAt, Instant resolvedAt) {
        this.zoneCode = zoneCode;
        this.occupiedSpaces = occupiedSpaces;
        this.capacity = capacity;
        this.detectedAt = detectedAt;
        this.resolvedAt = resolvedAt;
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

    public Instant detectedAt() {
        return detectedAt;
    }

    public Instant resolvedAt() {
        return resolvedAt;
    }

    public boolean active() {
        return resolvedAt == null;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ZoneOccupancyAlertDto that)) return false;
        return occupiedSpaces == that.occupiedSpaces && capacity == that.capacity
                && Objects.equals(zoneCode, that.zoneCode) && Objects.equals(detectedAt, that.detectedAt)
                && Objects.equals(resolvedAt, that.resolvedAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(zoneCode, occupiedSpaces, capacity, detectedAt, resolvedAt);
    }

    @Override
    public String toString() {
        return "ZoneOccupancyAlertDto[zoneCode=" + zoneCode + ", occupiedSpaces=" + occupiedSpaces
                + ", capacity=" + capacity + ", detectedAt=" + detectedAt + ", resolvedAt=" + resolvedAt + "]";
    }
}
