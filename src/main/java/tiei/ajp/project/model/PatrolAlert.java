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
 *
 * @param key the identity of the alert being reported
 * @param clearedAt the time the condition cleared, or {@code null} while active
 * @param report the submitted patrol report, if available
 */
public record PatrolAlert(Key key, Instant clearedAt, Report report) {
    public enum Type {OCCUPANCY_WARNING, ENTRY_TRAVEL_TIMEOUT, EXIT_TRAVEL_TIMEOUT, PARKING_OVERSTAY}

    /**
     * Identifies a notification by its type, affected location or visit, and detection episode.
     *
     * @param type the operational alert category
     * @param zoneCode the affected zone code, when applicable
     * @param spaceId the affected space ID, when applicable
     * @param sessionId the affected visit ID, when applicable
     * @param notifiedAt the time the patrol notification was raised
     * @param episode the sequence that distinguishes repeated detections
     */
    public record Key(Type type, String zoneCode, Long spaceId, Long sessionId, Instant notifiedAt, int episode) {
        public Key(Type type, String zoneCode, Long spaceId, Long sessionId, Instant notifiedAt) {
            this(type, zoneCode, spaceId, sessionId, notifiedAt, 0);
        }

        public static Key occupancy(ZoneOccupancyAlert alert) {
            return new Key(Type.OCCUPANCY_WARNING, alert.zoneCode(), null, null, alert.detectedAt(), alert.episode());
        }
    }

    /**
     * Records the officer, notes and time of a patrol follow-up.
     *
     * @param officerId the identifier of the patrol officer
     * @param notes the observations or actions included in the report
     * @param reportedAt the time the patrol report was submitted
     */
    public record Report(long officerId, String notes, Instant reportedAt) {
    }

    /**
     * Returns a copy with the alert's resolution time and its current patrol report.
     *
     * @param at the time the underlying condition was cleared
     * @return a new alert with the supplied resolution time
     */
    public PatrolAlert clear(Instant at) {
        return new PatrolAlert(key, at, report);
    }

    /**
     * Returns a copy with the submitted report and the original alert state.
     *
     * @param report the new officer report
     * @return a new alert with the supplied patrol report
     */
    public PatrolAlert withReport(Report report) {
        return new PatrolAlert(key, clearedAt, report);
    }
}
