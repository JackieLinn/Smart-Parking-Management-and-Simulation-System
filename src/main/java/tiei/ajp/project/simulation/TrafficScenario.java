/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.UserType;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Contains generated vehicle profiles and terminal directories for one traffic scenario.
 */
public class TrafficScenario {
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final List<TrafficVehicleProfile> profiles;
    private final Map<String, String> departures;
    private final Map<String, String> arrivals;
    private final Map<String, String> airlines;
    private final Map<String, ParkingUser> badges;
    private final Map<String, Long> departureOffsetsSeconds;
    private final int temporaryUnavailableSpacePercent;
    private final int temporaryUnavailableSeconds;

    private TrafficScenario(List<TrafficVehicleProfile> profiles, Map<String, String> departures,
                            Map<String, String> arrivals, Map<String, String> airlines,
                            Map<String, ParkingUser> badges, Map<String, Long> departureOffsetsSeconds,
                            int temporaryUnavailableSpacePercent,
                            int temporaryUnavailableSeconds) {
        this.profiles = List.copyOf(profiles);
        this.departures = Map.copyOf(departures);
        this.arrivals = Map.copyOf(arrivals);
        this.airlines = Map.copyOf(airlines);
        this.badges = Map.copyOf(badges);
        this.departureOffsetsSeconds = Map.copyOf(departureOffsetsSeconds);
        this.temporaryUnavailableSpacePercent = temporaryUnavailableSpacePercent;
        this.temporaryUnavailableSeconds = temporaryUnavailableSeconds;
    }

    static TrafficScenario ordinaryTraffic(int minStayMinutes, int maxStayMinutes) {
        return new TrafficScenario(List.of(new TrafficVehicleProfile("ordinary", 100, "SIM",
                4.4, 1.8, 1.5, "H1", null, null, null, null,
                minStayMinutes, maxStayMinutes, null, false, false, false, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), 0, 0);
    }

    static TrafficScenario read(InputStream input, String source) throws IOException {
        JsonNode root = JSON.readTree(input);
        require(root != null && root.isObject(), source, "root must be an object");
        require(integer(root, "schemaVersion", source) == 1, source, "unsupported schemaVersion");
        List<TrafficVehicleProfile> profiles = readProfiles(root.get("profiles"), source);
        int totalShare = profiles.stream().mapToInt(TrafficVehicleProfile::sharePercent).sum();
        require(totalShare == 100, source, "profile sharePercent values must sum to 100");
        Map<String, String> departures = stringDirectory(root.get("departures"), "departures", source);
        Map<String, String> arrivals = stringDirectory(root.get("arrivals"), "arrivals", source);
        Map<String, String> airlines = stringDirectory(root.get("airlines"), "airlines", source);
        Map<String, ParkingUser> badges = readBadges(root.get("badges"), source);
        validateReferences(profiles, departures, arrivals, airlines, badges, source);
        Map<String, Long> departureOffsets = longDirectory(root.get("departureOffsetsSeconds"),
                "departureOffsetsSeconds", source);
        int unavailablePercent = optionalInteger(root, "temporaryUnavailableSpacePercent", source, 0);
        int unavailableSeconds = optionalInteger(root, "temporaryUnavailableSeconds", source, 0);
        require(unavailablePercent >= 0 && unavailablePercent <= 100, source,
                "temporaryUnavailableSpacePercent must be between 0 and 100");
        require(unavailableSeconds >= 0, source, "temporaryUnavailableSeconds cannot be negative");
        require((unavailablePercent == 0) == (unavailableSeconds == 0), source,
                "temporary unavailability percent and duration must both be zero or positive");
        return new TrafficScenario(profiles, departures, arrivals, airlines, badges, departureOffsets,
                unavailablePercent, unavailableSeconds);
    }

    private static void validateReferences(List<TrafficVehicleProfile> profiles, Map<String, String> departures,
                                           Map<String, String> arrivals, Map<String, String> airlines,
                                           Map<String, ParkingUser> badges, String source) throws IOException {
        for (TrafficVehicleProfile profile : profiles) {
            if (profile.badge() != null) {
                ParkingUser user = badges.get(profile.badge().toUpperCase(java.util.Locale.ROOT));
                require(user != null, source, "profile references unknown badge: " + profile.badge());
                require(user.type() != UserType.OCCASIONAL, source, "profile badge cannot represent an occasional user");
            }
            if (profile.departingFlight() != null)
                require(departures.containsKey(profile.departingFlight().toUpperCase(java.util.Locale.ROOT)),
                        source, "profile references unknown departing flight: " + profile.departingFlight());
            if (profile.arrivingFlight() != null)
                require(arrivals.containsKey(profile.arrivingFlight().toUpperCase(java.util.Locale.ROOT)),
                        source, "profile references unknown arriving flight: " + profile.arrivingFlight());
            if (profile.airline() != null)
                require(airlines.containsKey(profile.airline().toUpperCase(java.util.Locale.ROOT)),
                        source, "profile references unknown airline: " + profile.airline());
            UserType type = profile.badge() == null ? UserType.OCCASIONAL
                    : badges.get(profile.badge().toUpperCase(java.util.Locale.ROOT)).type();
            require((type == UserType.OCCASIONAL) == (profile.badge() == null), source,
                    "only occasional users may omit a badge");
        }
    }

    void validateFor(ParkingLayout layout) {
        Set<String> halls = Set.copyOf(layout.hallCodes());
        for (TrafficVehicleProfile profile : profiles) {
            String hall = profile.hall();
            if (hall == null && profile.departingFlight() != null)
                hall = departures.get(profile.departingFlight().toUpperCase(java.util.Locale.ROOT));
            if (hall == null && profile.arrivingFlight() != null)
                hall = arrivals.get(profile.arrivingFlight().toUpperCase(java.util.Locale.ROOT));
            if (hall == null && profile.airline() != null)
                hall = airlines.get(profile.airline().toUpperCase(java.util.Locale.ROOT));
            if (!halls.contains(hall)) {
                throw new IllegalArgumentException("Traffic profile " + profile.code()
                        + " resolves to a hall that is not in the parking layout: " + hall);
            }
        }
    }

    private static List<TrafficVehicleProfile> readProfiles(JsonNode values, String source) throws IOException {
        require(values != null && values.isArray() && values.size() > 0, source, "profiles must be a non-empty array");
        List<TrafficVehicleProfile> profiles = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        for (JsonNode value : values) {
            String code = text(value, "code", source);
            require(codes.add(code), source, "duplicate profile code: " + code);
            profiles.add(new TrafficVehicleProfile(code, integer(value, "sharePercent", source),
                    text(value, "platePrefix", source), decimal(value, "lengthMeters", source),
                    decimal(value, "widthMeters", source), decimal(value, "heightMeters", source),
                    optionalText(value, "hall", source), optionalText(value, "departingFlight", source),
                    optionalText(value, "arrivingFlight", source), optionalText(value, "airline", source),
                    optionalText(value, "badge", source), integer(value, "minStayMinutes", source),
                    integer(value, "maxStayMinutes", source), optionalInteger(value, "declaredStayMinutes", source),
                    bool(value, "needsCharging", source),
                    bool(value, "needsAccessibleSpace", source), bool(value, "verifiedAccessiblePermit", source),
                    optionalInteger(value, "wrongParkingPercent", source, legacyPercent(value, "wrongParking", source)),
                    optionalInteger(value, "accessibleViolationPercent", source, 0),
                    optionalInteger(value, "entryDelayPercent", source, 0),
                    optionalInteger(value, "entryDelaySeconds", source, 0),
                    optionalInteger(value, "exitDelayPercent", source, 0),
                    optionalInteger(value, "exitDelaySeconds", source, 0),
                    optionalInteger(value, "cameraFaultPercent", source, 0),
                    optionalInteger(value, "sensorFaultPercent", source, 0),
                    optionalInteger(value, "deviceFaultAfterSeconds", source, 0),
                    optionalInteger(value, "deviceFaultDurationSeconds", source, 0)));
        }
        return profiles;
    }

    private static Map<String, String> stringDirectory(JsonNode node, String name, String source) throws IOException {
        require(node != null && node.isObject(), source, name + " must be an object");
        Map<String, String> result = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            require(entry.getValue().isTextual() && !entry.getValue().textValue().isBlank(),
                    source, name + " values must be non-empty strings");
            result.put(entry.getKey().toUpperCase(java.util.Locale.ROOT), entry.getValue().textValue());
        }
        return result;
    }

    private static Map<String, Long> longDirectory(JsonNode node, String name, String source) throws IOException {
        if (node == null) return Map.of();
        require(node.isObject(), source, name + " must be an object");
        Map<String, Long> result = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            require(entry.getValue().canConvertToLong() && entry.getValue().longValue() >= 0,
                    source, name + " values must be non-negative integers");
            result.put(entry.getKey().toUpperCase(java.util.Locale.ROOT), entry.getValue().longValue());
        }
        return result;
    }

    private static Map<String, ParkingUser> readBadges(JsonNode values, String source) throws IOException {
        require(values != null && values.isArray(), source, "badges must be an array");
        Map<String, ParkingUser> result = new LinkedHashMap<>();
        for (JsonNode value : values) {
            String badge = text(value, "code", source).toUpperCase(java.util.Locale.ROOT);
            long id = longValue(value, "userId", source);
            String name = text(value, "displayName", source);
            UserType type;
            try {
                type = UserType.valueOf(text(value, "userType", source));
            } catch (IllegalArgumentException error) {
                throw new IOException(source + ": unknown badge userType", error);
            }
            require(type != UserType.OCCASIONAL, source, "occasional users must not use staff badges");
            require(result.putIfAbsent(badge, new ParkingUser(id, name, type)) == null,
                    source, "duplicate badge code: " + badge);
        }
        return result;
    }

    private static String text(JsonNode node, String field, String source) throws IOException {
        JsonNode value = node == null ? null : node.get(field);
        require(value != null && value.isTextual() && !value.textValue().isBlank(),
                source, "missing or invalid field " + field);
        return value.textValue().strip();
    }

    private static String optionalText(JsonNode node, String field, String source) throws IOException {
        JsonNode value = node == null ? null : node.get(field);
        require(value == null || value.isNull() || value.isTextual(), source, "invalid field " + field);
        return value == null || value.isNull() || value.textValue().isBlank() ? null : value.textValue().strip();
    }

    private static int integer(JsonNode node, String field, String source) throws IOException {
        JsonNode value = node == null ? null : node.get(field);
        require(value != null && value.canConvertToInt(), source, "missing or invalid integer field " + field);
        return value.intValue();
    }

    private static Integer optionalInteger(JsonNode node, String field, String source) throws IOException {
        JsonNode value = node == null ? null : node.get(field);
        require(value == null || value.isNull() || value.canConvertToInt(), source, "invalid integer field " + field);
        return value == null || value.isNull() ? null : value.intValue();
    }

    private static int optionalInteger(JsonNode node, String field, String source, int defaultValue) throws IOException {
        Integer value = optionalInteger(node, field, source);
        return value == null ? defaultValue : value;
    }

    private static long longValue(JsonNode node, String field, String source) throws IOException {
        JsonNode value = node == null ? null : node.get(field);
        require(value != null && value.canConvertToLong(), source, "missing or invalid integer field " + field);
        return value.longValue();
    }

    private static double decimal(JsonNode node, String field, String source) throws IOException {
        JsonNode value = node == null ? null : node.get(field);
        require(value != null && value.isNumber(), source, "missing or invalid numeric field " + field);
        return value.doubleValue();
    }

    private static boolean bool(JsonNode node, String field, String source) throws IOException {
        JsonNode value = node == null ? null : node.get(field);
        require(value != null && value.isBoolean(), source, "missing or invalid boolean field " + field);
        return value.booleanValue();
    }

    private static int legacyPercent(JsonNode node, String field, String source) throws IOException {
        JsonNode value = node == null ? null : node.get(field);
        require(value == null || value.isNull() || value.isBoolean(), source, "invalid boolean field " + field);
        return value != null && value.booleanValue() ? 100 : 0;
    }

    private static void require(boolean condition, String source, String message) throws IOException {
        if (!condition) throw new IOException(source + ": " + message);
    }

    List<TrafficVehicleProfile> profiles() {
        return profiles;
    }

    Map<String, String> departures() {
        return departures;
    }

    Map<String, String> arrivals() {
        return arrivals;
    }

    Map<String, String> airlines() {
        return airlines;
    }

    Map<String, ParkingUser> badges() {
        return badges;
    }

    Map<String, Long> departureOffsetsSeconds() {
        return departureOffsetsSeconds;
    }

    int temporaryUnavailableSpacePercent() {
        return temporaryUnavailableSpacePercent;
    }

    int temporaryUnavailableSeconds() {
        return temporaryUnavailableSeconds;
    }
}
