/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.time.Instant;

/**
 * An 80 percent zone warning period returned to a presentation layer.
 *
 * @param zoneCode       the affected zone
 * @param occupiedSpaces the occupied-space count when the warning began
 * @param capacity       the configured zone capacity
 * @param detectedAt     the time the warning began
 * @param resolvedAt     the time occupancy dropped below the warning threshold, or {@code null} while active
 */
public record ZoneOccupancyAlertDto(String zoneCode, int occupiedSpaces, int capacity,
                                    Instant detectedAt, Instant resolvedAt) {
    public boolean active() {
        return resolvedAt == null;
    }
}
