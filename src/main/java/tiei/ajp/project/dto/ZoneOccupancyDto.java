/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

/**
 * Current actual occupancy of a configured zone.
 *
 * @param zoneCode         the zone code
 * @param occupiedSpaces   the count of actually occupied spaces
 * @param capacity         the configured space count
 * @param occupancyPercent the actual occupancy percentage
 * @param warningActive    whether the 80 percent warning threshold is reached
 * @param allocationPaused whether the 90 percent allocation threshold is reached
 */
public record ZoneOccupancyDto(String zoneCode, int occupiedSpaces, int capacity, double occupancyPercent,
                               boolean warningActive, boolean allocationPaused) {
}
