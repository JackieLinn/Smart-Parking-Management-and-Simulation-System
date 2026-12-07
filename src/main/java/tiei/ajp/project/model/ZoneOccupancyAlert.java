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
 * Records one active period during which a zone is at or above the 80 percent warning threshold.
 */
public record ZoneOccupancyAlert(String zoneCode, int occupiedSpaces, int capacity,
                                 Instant detectedAt, Instant resolvedAt) {
    public ZoneOccupancyAlert {
        zoneCode = Objects.requireNonNull(zoneCode, "Zone code is required");
        detectedAt = Objects.requireNonNull(detectedAt, "Detection time is required");
        if (zoneCode.isBlank() || capacity <= 0 || occupiedSpaces < 0 || occupiedSpaces > capacity) {
            throw new IllegalArgumentException("Invalid zone occupancy alert counts");
        }
        if (resolvedAt != null && resolvedAt.isBefore(detectedAt)) {
            throw new IllegalArgumentException("Resolution time precedes detection time");
        }
    }

    /**
     * Checks whether this warning period is still active.
     *
     * @return whether the alert has not been resolved
     */
    public boolean active() {
        return resolvedAt == null;
    }

    /**
     * Marks this warning period resolved when actual occupancy drops below 80 percent.
     *
     * @param at the time the zone left the warning state
     * @return the resolved alert
     */
    public ZoneOccupancyAlert resolve(Instant at) {
        Objects.requireNonNull(at, "Resolution time is required");
        if (at.isBefore(detectedAt)) {
            throw new IllegalArgumentException("Resolution time precedes detection time");
        }
        return new ZoneOccupancyAlert(zoneCode, occupiedSpaces, capacity, detectedAt, at);
    }
}
