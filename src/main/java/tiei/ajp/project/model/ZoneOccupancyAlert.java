/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Records one active period at or above a zone occupancy threshold.
 */
public class ZoneOccupancyAlert {
    private final String zoneCode;
    private final int occupiedSpaces;
    private final int capacity;
    private final Instant detectedAt;
    private final Instant resolvedAt;
    private final int episode;

    public ZoneOccupancyAlert(String zoneCode, int occupiedSpaces, int capacity,
                              Instant detectedAt, Instant resolvedAt) {
        this(zoneCode, occupiedSpaces, capacity, detectedAt, resolvedAt, 0);
    }

    public ZoneOccupancyAlert(String zoneCode, int occupiedSpaces, int capacity,
                              Instant detectedAt, Instant resolvedAt, int episode) {
        this.zoneCode = Objects.requireNonNull(zoneCode, "Zone code is required");
        this.detectedAt = Objects.requireNonNull(detectedAt, "Detection time is required");
        if (this.zoneCode.isBlank() || capacity <= 0 || occupiedSpaces < 0 || occupiedSpaces > capacity) {
            throw new IllegalArgumentException("Invalid zone occupancy alert counts");
        }
        if (resolvedAt != null && resolvedAt.isBefore(detectedAt)) {
            throw new IllegalArgumentException("Resolution time precedes detection time");
        }
        this.occupiedSpaces = occupiedSpaces;
        this.capacity = capacity;
        this.resolvedAt = resolvedAt;
        this.episode = episode;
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

    public int episode() {
        return episode;
    }

    /**
     * Marks this period resolved when actual occupancy drops below its threshold.
     *
     * @param at the time the zone left the warning state
     * @return the resolved alert
     */
    public ZoneOccupancyAlert resolve(Instant at) {
        Objects.requireNonNull(at, "Resolution time is required");
        if (at.isBefore(detectedAt)) {
            throw new IllegalArgumentException("Resolution time precedes detection time");
        }
        return new ZoneOccupancyAlert(zoneCode, occupiedSpaces, capacity, detectedAt, at, episode);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ZoneOccupancyAlert that)) return false;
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
        return "ZoneOccupancyAlert[zoneCode=" + zoneCode + ", occupiedSpaces=" + occupiedSpaces
                + ", capacity=" + capacity + ", detectedAt=" + detectedAt + ", resolvedAt=" + resolvedAt + "]";
    }
}
