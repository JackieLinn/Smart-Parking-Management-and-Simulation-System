/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingZone;
import tiei.ajp.project.model.UserType;

/**
 * Parameters for a finite run of randomly generated vehicles.
 */
public class TrafficSettings {
    final int timeScale;
    final int vehicleCount;
    private final int referenceSpaces;
    final long randomSeed;
    final int minArrivalGapSeconds;
    final int maxArrivalGapSeconds;
    final Duration travelTime;
    final TrafficScenario scenario;
    private final TrafficScenario baseScenario;
    final boolean automaticMonthlyBilling;
    final Set<String> repeatVisitProfiles;
    final int patrolOfficerCount;
    private final Properties savedSettings;
    private final TrafficConfiguration configuration;
    private String profileJson;
    private static final ObjectMapper JSON = new ObjectMapper();

    private TrafficSettings(Properties properties, TrafficScenario scenario) {
        this(properties, scenario, null);
    }

    private TrafficSettings(Properties properties, TrafficScenario scenario, TrafficConfiguration configuration) {
        this.configuration = configuration;
        baseScenario = scenario;
        this.scenario = configuration == null ? scenario : scenario.configured(configuration);
        savedSettings = new Properties();
        savedSettings.putAll(properties);
        timeScale = configuration == null ? positiveInt(properties, "timeScale") : configuration.timeScale();
        vehicleCount = configuration == null ? positiveInt(properties, "traffic.vehicleCount") : configuration.vehicles();
        referenceSpaces = properties.containsKey("traffic.referenceSpaces")
                ? positiveInt(properties, "traffic.referenceSpaces") : 0;
        randomSeed = configuration == null ? longValue(properties, "traffic.randomSeed") : configuration.randomSeed();
        minArrivalGapSeconds = configuration == null ? positiveInt(properties, "traffic.arrivalGap.minSeconds")
                : configuration.minimumArrivalGap();
        maxArrivalGapSeconds = configuration == null ? positiveInt(properties, "traffic.arrivalGap.maxSeconds")
                : configuration.maximumArrivalGap();
        travelTime = Duration.ofSeconds(configuration == null ? positiveInt(properties, "traffic.travelSeconds")
                : configuration.travelSeconds());
        String automaticBilling = properties.getProperty("traffic.autoDebitMonthlyBills", "true").strip();
        if (!automaticBilling.equalsIgnoreCase("true") && !automaticBilling.equalsIgnoreCase("false")) {
            throw new IllegalArgumentException("traffic.autoDebitMonthlyBills must be true or false");
        }
        automaticMonthlyBilling = Boolean.parseBoolean(automaticBilling);
        repeatVisitProfiles = Arrays.stream(properties.getProperty("traffic.repeatVisitProfiles", "").split(","))
                .map(String::strip).filter(code -> !code.isEmpty()).collect(Collectors.toUnmodifiableSet());
        var knownProfiles = scenario.profiles().stream().map(TrafficVehicleProfile::code).toList();
        if (!knownProfiles.containsAll(repeatVisitProfiles)) {
            throw new IllegalArgumentException("traffic.repeatVisitProfiles contains an unknown traffic profile");
        }
        patrolOfficerCount = positiveInt(properties, "traffic.patrolOfficerCount", 1);
        if (maxArrivalGapSeconds < minArrivalGapSeconds) {
            throw new IllegalArgumentException("Traffic arrival maximum must be at least the minimum");
        }
        if (vehicleCount < this.scenario.profiles().size()) {
            throw new IllegalArgumentException("traffic.vehicleCount must be at least the number of traffic profiles");
        }
    }

    public static TrafficSettings loadDefault() {
        return fromScenario(readBundledProperties(), TrafficSettings.class::getResourceAsStream);
    }

    public static TrafficSettings from(Properties properties) {
        return new TrafficSettings(properties, ordinaryTraffic(properties));
    }

    public int timeScale() {
        return timeScale;
    }

    int vehicleCountFor(int spaces) {
        if (configuration != null || referenceSpaces == 0) {
            return vehicleCount;
        }
        long scaled = Math.round((double) vehicleCount * spaces / referenceSpaces);
        return Math.toIntExact(Math.max(scenario.profiles().size(), scaled));
    }

    public int patrolOfficerCount() {
        return patrolOfficerCount;
    }

    public List<String> profileCodes() {
        return scenario.profiles().stream().map(TrafficVehicleProfile::code).toList();
    }

    public TrafficConfiguration configurationFor(ParkingLayout layout) {
        if (configuration != null) return configuration;
        var plan = scenario.arrivalPlan();
        return new TrafficConfiguration(timeScale, vehicleCountFor(layout.spaces().size()), randomSeed,
                (int) travelTime.toSeconds(), minArrivalGapSeconds, maxArrivalGapSeconds,
                plan == null ? 0 : plan.windowSeconds(), 0, Map.of(),
                scenario.profiles().stream().map(TrafficVehicleProfile::configuration).toList());
    }

    public TrafficSettings withConfiguration(TrafficConfiguration options) {
        var result = new TrafficSettings(savedSettings, baseScenario, options);
        result.profileJson = profileJson;
        return result;
    }

    int maxOnSite() {
        return configuration == null ? 0 : configuration.maxOnSite();
    }

    Map<String, Integer> zonePercentages() {
        return configuration == null ? Map.of() : configuration.zonePercentages();
    }

    /**
     * Checks the scenario against the airport layout and validates configured zone targets and transport stay limits.
     *
     * @param layout the configured airport parking layout
     * @param transportStayLimit the maximum declared stay allowed for a transport pass visit
     */
    public void validateFor(ParkingLayout layout, Duration transportStayLimit) {
        scenario.validateFor(layout);
        if (configuration == null) return;
        var zones = layout.zones().stream().map(ParkingZone::code).toList();
        if (!zonePercentages().isEmpty() && !zonePercentages().keySet().equals(Set.copyOf(zones))) {
            throw new IllegalArgumentException("Zone percentages do not match this airport");
        }
        for (var profile : scenario.profiles()) {
            if (profile.badge() != null && scenario.badges().get(profile.badge().toUpperCase(Locale.ROOT)).type()
                    == UserType.TRANSPORT_OPERATOR) {
                int declared = profile.declaredStayMinutes() == null ? profile.maxStayMinutes() : profile.declaredStayMinutes();
                if (Duration.ofMinutes(declared).compareTo(transportStayLimit) > 0) {
                    throw new IllegalArgumentException("Transport stay limit: " + profile.code());
                }
            }
        }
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
        String source = profileFile.isEmpty() ? null : readProfile(profileFile, openResource);
        var trafficScenario = source == null ? ordinaryTraffic(settings) : readScenario(source, profileFile);
        var result = new TrafficSettings(settings, trafficScenario);
        result.profileJson = source;
        return result;
    }

    /**
     * Serializes the start time, vehicle count and settings used to reconstruct the run.
     *
     * @param start the instant at which simulated time starts
     * @param count the planned number of visits
     * @return the JSON settings snapshot stored for the run
     */
    String snapshot(Instant start, int count) {
        var root = JSON.createObjectNode();
        root.put("start", start.toString());
        root.put("count", count);
        root.set("settings", JSON.valueToTree(savedSettings));
        if (profileJson != null) root.put("profiles", profileJson);
        if (configuration != null) root.set("configuration", JSON.valueToTree(configuration));
        return root.toString();
    }

    /**
     * Restores the settings and profiles recorded when the run was created.
     *
     * @param snapshot the serialized run settings
     * @return the restored traffic settings
     * @throws UncheckedIOException if the saved settings cannot be parsed
     */
    public static TrafficSettings fromSnapshot(String snapshot) {
        try {
            var root = JSON.readTree(snapshot);
            var settings = new Properties();
            Map<String, String> values = JSON.convertValue(root.path("settings"), new TypeReference<>() {
            });
            settings.putAll(values);
            String profile = root.path("profiles").asText(null);
            var options = root.get("configuration");
            var result = new TrafficSettings(settings, profile == null ? ordinaryTraffic(settings)
                    : readScenario(profile, "saved traffic scenario"),
                    options == null ? null : JSON.treeToValue(options, TrafficConfiguration.class));
            result.profileJson = profile;
            return result;
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static TrafficScenario ordinaryTraffic(Properties properties) {
        int minStay = positiveInt(properties, "traffic.stay.minMinutes");
        int maxStay = positiveInt(properties, "traffic.stay.maxMinutes");
        if (maxStay < minStay) {
            throw new IllegalArgumentException("Traffic stay maximum must be at least the minimum");
        }
        return TrafficScenario.ordinaryTraffic(minStay, maxStay);
    }

    private static String readProfile(String resource, Function<String, InputStream> openResource) {
        String path = resource.startsWith("/") ? resource : "/" + resource;
        try (InputStream input = openResource.apply(path)) {
            if (input == null) throw new IOException("Missing traffic profile resource: " + path);
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new UncheckedIOException("Cannot load traffic profile resource: " + path, error);
        }
    }

    private static TrafficScenario readScenario(String json, String source) {
        try {
            return TrafficScenario.read(new java.io.ByteArrayInputStream(
                    json.getBytes(java.nio.charset.StandardCharsets.UTF_8)), source);
        } catch (IOException error) {
            throw new UncheckedIOException("Cannot load traffic profile " + source, error);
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
