/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import java.util.Locale;
import java.util.Objects;

/**
 * Produces the plate reading that a camera would send to its device driver.
 */
class SimulatedCamera {
    String capturePlate(String visiblePlate) {
        String reading = Objects.requireNonNull(visiblePlate, "A visible plate is required")
                .strip().toUpperCase(Locale.ROOT);
        if (reading.isEmpty()) {
            throw new IllegalArgumentException("A visible plate is required");
        }
        return reading;
    }
}
