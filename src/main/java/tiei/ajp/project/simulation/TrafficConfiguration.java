/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import java.util.List;
import java.util.Map;

/**
 * Operator settings for a new simulation, stored with the run when applied.
 */
public record TrafficConfiguration(int timeScale, int vehicles, long randomSeed, int travelSeconds,
                                   int minimumArrivalGap, int maximumArrivalGap, long arrivalWindowSeconds,
                                   int maxOnSite, Map<String, Integer> zonePercentages, List<Profile> profiles) {
    public TrafficConfiguration {
        zonePercentages = Map.copyOf(zonePercentages);
        profiles = List.copyOf(profiles);
        if (timeScale <= 0 || vehicles < profiles.size() || travelSeconds <= 0 || maxOnSite < 0
                || minimumArrivalGap <= 0 || maximumArrivalGap < minimumArrivalGap || arrivalWindowSeconds < 0) {
            throw new IllegalArgumentException("Invalid simulation counts, rates or arrival times");
        }
        if (!zonePercentages.isEmpty()
                && (zonePercentages.values().stream().anyMatch(value -> value < 0 || value > 100)
                || zonePercentages.values().stream().mapToInt(Integer::intValue).sum() != 100)) {
            throw new IllegalArgumentException("Zone percentages must total 100");
        }
    }

    public record Profile(int minStay, int maxStay, int declaredStay, int wrongParking, int accessibleViolation,
                          int entryDelay, int entryDelaySeconds, int exitDelay, int exitDelaySeconds,
                          int cameraFault, int sensorFault, int faultAfterSeconds, int faultDurationSeconds) {
        public Profile {
            if (declaredStay < 0) throw new IllegalArgumentException("Declared stay cannot be negative");
        }
    }
}
