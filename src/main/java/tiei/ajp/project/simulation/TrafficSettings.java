/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Properties;
import java.util.function.Function;

/**
 * Parameters for a finite run of randomly generated vehicles.
 */
public class TrafficSettings {
    final int timeScale;
    final int vehicleCount;
    private final String layoutResource;
    private final int referenceSpaces;
    final long randomSeed;
    final int minArrivalGapSeconds;
    final int maxArrivalGapSeconds;
    final Duration travelTime;
    final TrafficScenario scenario;
    final boolean automaticMonthlyBilling;
    final int patrolOfficerCount;

    private TrafficSettings(Properties properties, TrafficScenario scenario, String layoutResource) {
        this.scenario = scenario;
        this.layoutResource = layoutResource;
        timeScale = positiveInt(properties, "timeScale");
        vehicleCount = positiveInt(properties, "traffic.vehicleCount");
        referenceSpaces = properties.containsKey("traffic.referenceSpaces")
                ? positiveInt(properties, "traffic.referenceSpaces") : 0;
        randomSeed = longValue(properties, "traffic.randomSeed");
        minArrivalGapSeconds = positiveInt(properties, "traffic.arrivalGap.minSeconds");
        maxArrivalGapSeconds = positiveInt(properties, "traffic.arrivalGap.maxSeconds");
        travelTime = Duration.ofSeconds(positiveInt(properties, "traffic.travelSeconds"));
        String automaticBilling = properties.getProperty("traffic.autoDebitMonthlyBills", "true").strip();
        if (!automaticBilling.equalsIgnoreCase("true") && !automaticBilling.equalsIgnoreCase("false")) {
            throw new IllegalArgumentException("traffic.autoDebitMonthlyBills must be true or false");
        }
        automaticMonthlyBilling = Boolean.parseBoolean(automaticBilling);
        patrolOfficerCount = positiveInt(properties, "traffic.patrolOfficerCount", 1);
        if (maxArrivalGapSeconds < minArrivalGapSeconds) {
            throw new IllegalArgumentException("Traffic arrival maximum must be at least the minimum");
        }
        if (vehicleCount < scenario.profiles().size()) {
            throw new IllegalArgumentException("traffic.vehicleCount must be at least the number of traffic profiles");
        }
    }

    public static TrafficSettings loadDefault() {
        return fromScenario(readBundledProperties(), TrafficSettings.class::getResourceAsStream);
    }

    public static TrafficSettings from(Properties properties) {
        return new TrafficSettings(properties, ordinaryTraffic(properties), "");
    }

    public int timeScale() {
        return timeScale;
    }

    public String layoutResource() {
        return layoutResource;
    }

    int vehicleCountFor(int spaces) {
        if (referenceSpaces == 0) {
            return vehicleCount;
        }
        long scaled = Math.round((double) vehicleCount * spaces / referenceSpaces);
        return Math.toIntExact(Math.max(scenario.profiles().size(), scaled));
    }

    public int patrolOfficerCount() {
        return patrolOfficerCount;
    }

    static Properties readBundledProperties() {
        return readProperties("/simulation.properties", TrafficSettings.class::getResourceAsStream);
    }

    public static TrafficSettings fromScenario(Properties main, Function<String, InputStream> openResource) {
        String scenario = main.getProperty("scenario", "").strip();
        if (scenario.isEmpty()) {
            throw new IllegalArgumentException("simulation.properties must specify a scenario resource");
        }
        String resource = scenario.startsWith("/") ? scenario : "/" + scenario;
        Properties settings = readProperties(resource, openResource);
        settings.setProperty("timeScale", main.getProperty("timeScale", ""));
        settings.putIfAbsent("traffic.patrolOfficerCount", "1");
        String profileFile = settings.getProperty("traffic.profileFile", "").strip();
        TrafficScenario trafficScenario = profileFile.isEmpty() ? ordinaryTraffic(settings)
                : readScenario(profileFile, openResource);
        return new TrafficSettings(settings, trafficScenario, main.getProperty("layout", "").strip());
    }

    private static TrafficScenario ordinaryTraffic(Properties properties) {
        int minStay = positiveInt(properties, "traffic.stay.minMinutes");
        int maxStay = positiveInt(properties, "traffic.stay.maxMinutes");
        if (maxStay < minStay) {
            throw new IllegalArgumentException("Traffic stay maximum must be at least the minimum");
        }
        return TrafficScenario.ordinaryTraffic(minStay, maxStay);
    }

    private static TrafficScenario readScenario(String resource, Function<String, InputStream> openResource) {
        String path = resource.startsWith("/") ? resource : "/" + resource;
        try (InputStream input = openResource.apply(path)) {
            if (input == null) throw new IOException("Missing traffic profile resource: " + path);
            return TrafficScenario.read(input, path);
        } catch (IOException error) {
            throw new UncheckedIOException("Cannot load traffic profile resource: " + path, error);
        }
    }

    private static Properties readProperties(String resource, Function<String, InputStream> openResource) {
        Properties settings = new Properties();
        try (var input = openResource.apply(resource)) {
            if (input == null) {
                throw new IOException("Missing simulation resource: " + resource);
            }
            settings.load(input);
            return settings;
        } catch (IOException error) {
            throw new UncheckedIOException("Cannot load simulation resource: " + resource, error);
        }
    }

    static int positiveInt(Properties properties, String key) {
        return positiveInt(properties, key, -1);
    }

    private static int positiveInt(Properties properties, String key, int defaultValue) {
        if (defaultValue > 0 && !properties.containsKey(key)) return defaultValue;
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
