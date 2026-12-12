/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.time.Instant;

/**
 * A notification sent to the patrol queue when an operational alert is raised.
 */
public record PatrolAlert(Key key, Instant clearedAt, Report report) {
    public enum Type {OCCUPANCY_WARNING, ENTRY_TRAVEL_TIMEOUT, EXIT_TRAVEL_TIMEOUT, PARKING_OVERSTAY}

    public record Key(Type type, String zoneCode, Long spaceId, Long sessionId, Instant notifiedAt, int episode) {
        public Key(Type type, String zoneCode, Long spaceId, Long sessionId, Instant notifiedAt) {
            this(type, zoneCode, spaceId, sessionId, notifiedAt, 0);
        }

        public static Key occupancy(ZoneOccupancyAlert alert) {
            return new Key(Type.OCCUPANCY_WARNING, alert.zoneCode(), null, null, alert.detectedAt(), alert.episode());
        }
    }

    public record Report(long officerId, String notes, Instant reportedAt) {
    }

    public PatrolAlert clear(Instant at) {
        return new PatrolAlert(key, at, report);
    }

    public PatrolAlert withReport(Report report) {
        return new PatrolAlert(key, clearedAt, report);
    }
}
