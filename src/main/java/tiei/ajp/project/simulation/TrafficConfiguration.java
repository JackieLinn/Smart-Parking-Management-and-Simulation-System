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
 *
 * @param timeScale the number of simulated seconds per real second
 * @param vehicles the number of visits planned for the run
 * @param randomSeed the seed used to generate traffic
 * @param travelSeconds the base driving time inside the facility in seconds
 * @param minimumArrivalGap the shortest interval between gap-based arrivals in seconds
 * @param maximumArrivalGap the longest interval between gap-based arrivals in seconds
 * @param arrivalWindowSeconds the duration of a scheduled arrival plan in seconds, or zero for gap-based arrivals
 * @param maxOnSite the maximum number of admitted vehicles on site, or zero for no limit
 * @param zonePercentages the requested arrival shares by zone, or an empty map for the scenario defaults
 * @param profiles the per-profile settings in scenario order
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
