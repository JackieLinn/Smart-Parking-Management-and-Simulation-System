/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Properties;

/**
 * Parameters for a finite run of randomly generated vehicles.
 */
public class TrafficSettings {
    final int timeScale;
    final int vehicleCount;
    final long randomSeed;
    final int minArrivalGapSeconds;
    final int maxArrivalGapSeconds;
    final int minStayMinutes;
    final int maxStayMinutes;
    final Duration travelTime;

    private TrafficSettings(Properties properties) {
        timeScale = positiveInt(properties, "timeScale");
        vehicleCount = positiveInt(properties, "traffic.vehicleCount");
        randomSeed = longValue(properties, "traffic.randomSeed");
        minArrivalGapSeconds = positiveInt(properties, "traffic.arrivalGap.minSeconds");
        maxArrivalGapSeconds = positiveInt(properties, "traffic.arrivalGap.maxSeconds");
        minStayMinutes = positiveInt(properties, "traffic.stay.minMinutes");
        maxStayMinutes = positiveInt(properties, "traffic.stay.maxMinutes");
        travelTime = Duration.ofSeconds(positiveInt(properties, "traffic.travelSeconds"));
        if (maxArrivalGapSeconds < minArrivalGapSeconds || maxStayMinutes < minStayMinutes) {
            throw new IllegalArgumentException("Traffic arrival and stay maximums must be at least their minimums");
        }
    }

    public static TrafficSettings loadDefault() {
        return from(readBundledProperties());
    }

    public static TrafficSettings from(Properties properties) {
        return new TrafficSettings(properties);
    }

    static Properties readBundledProperties() {
        Properties settings = new Properties();
        try (var input = TrafficSettings.class.getResourceAsStream("/simulation.properties")) {
            if (input == null) {
                throw new IOException("Missing simulation.properties");
            }
            settings.load(input);
            return settings;
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    static int positiveInt(Properties properties, String key) {
        long value = longValue(properties, key);
        if (value <= 0 || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(key + " must be a positive integer");
        }
        return (int) value;
    }

    private static long longValue(Properties properties, String key) {
        String value = properties.getProperty(key, "").strip();
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException(key + " must be an integer", error);
        }
    }
}
