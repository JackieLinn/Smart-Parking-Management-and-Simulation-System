/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.utils;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingZone;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Loads a UTF-8 airport layout from the application resources or an external file.
 */
public class ParkingLayoutLoader {
    private static final String DEFAULT_RESOURCE = "/data/parking-layout.json";
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    /**
     * Loads the parking layout bundled with the application.
     *
     * @return the validated and generated parking layout
     * @throws IOException if the bundled configuration is missing, unreadable, or invalid
     */
    public static ParkingLayout loadDefault() throws IOException {
        return loadResource(DEFAULT_RESOURCE);
    }

    public static ParkingLayout loadJson(String json, String source) throws IOException {
        try (var input = new java.io.ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            return read(input, source);
        }
    }

    /**
     * Loads a JSON layout from the root of the application resources.
     *
     * @param resource the layout resource path on the classpath
     * @return the parking layout loaded from the requested resource
     * @throws IOException if the resource cannot be opened or parsed
     */
    public static ParkingLayout loadResource(String resource) throws IOException {
        String path = resource.startsWith("/") ? resource : "/" + resource;
        try (InputStream input = ParkingLayoutLoader.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IOException("Missing layout resource: " + path);
            }
            return read(input, path);
        }
    }

    /**
     * Loads the parking layout from an external JSON file.
     *
     * @param path the path to the layout JSON file
     * @return the validated and generated parking layout
     * @throws IOException if the file cannot be read or contains an invalid layout
     */
    public static ParkingLayout load(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            return read(input, path.toString());
        }
    }

    /**
     * Parses, validates, and expands the configuration into a parking layout.
     *
     * @param input  the input stream containing the JSON
     * @param source the configuration name used in error messages
     * @return the validated and generated parking layout
     * @throws IOException if parsing or layout validation fails
     */
    private static ParkingLayout read(InputStream input, String source) throws IOException {
        try {
            JsonNode document = JSON.readTree(input);
            LayoutJson root = new LayoutJson(document, "$");
            LayoutJson version = root.field("schemaVersion");
            version.require(version.positiveInt() == 1, "unsupported schema version");

            Map<Long, String> halls = new LinkedHashMap<>();
            Map<String, Integer> hallOrder = new LinkedHashMap<>();
            readHalls(root.field("halls"), halls, hallOrder);
            Map<String, Long> hallIdsByCode = new LinkedHashMap<>();
            halls.forEach((id, code) -> hallIdsByCode.put(code, id));
            LayoutJson map = root.field("map");
            map.field("orientation").expect("north-up");
            map.field("hallRow").expect("north");
            map.field("zoneRow").expect("south");
            List<String> orderedHalls = orderedCodes(map.field("hallOrder"), hallOrder);
            Map<String, Long> hallIds = new LinkedHashMap<>();
            orderedHalls.forEach(code -> hallIds.put(code, hallIdsByCode.get(code)));
            Map<String, ZoneDefinition> definitions = readZones(root.field("zones"), halls);
            Map<String, Integer> zoneOrder = new LinkedHashMap<>();
            definitions.forEach((code, zone) -> zoneOrder.put(code, zone.order));
            List<ZoneDefinition> orderedZones = orderedCodes(map.field("zoneOrder"), zoneOrder).stream()
                    .map(definitions::get).toList();
            Set<String> servedHalls = new HashSet<>();
            orderedZones.forEach(zone -> servedHalls.addAll(zone.zone.hallCodes()));
            root.field("zones").require(servedHalls.containsAll(orderedHalls), "each hall must be served by a zone");

            Map<String, ParkingLayout.Gate> gates = readGates(root.field("gates"), definitions.keySet());
            LayoutJson airport = root.field("airport");
            LayoutGeometry geometry = new LayoutGeometry(map);
            // The main road follows map order, regardless of the order of the zone declarations.
            LayoutJson connectedZones = map.field("mainRoad").field("connectsZones");
            connectedZones.require(connectedZones.strings()
                            .equals(orderedZones.stream().map(zone -> zone.zone.code()).toList()),
                    "must match map.zoneOrder");

            return new ParkingLayoutGenerator(geometry, new SpaceAllocationRules(root)).generate(
                    airport.field("code").text(), airport.field("name").text(), hallIds, orderedZones, gates);
        } catch (IOException | IllegalArgumentException | ArithmeticException exception) {
            throw new IOException("Cannot load parking layout " + source + ": " + exception.getMessage(), exception);
        }
    }

    /**
     * Collects the hall IDs, display codes, and order values from the configuration.
     *
     * @param halls the JSON array of hall definitions
     * @param byId  the map populated with hall codes by ID
     * @param order the map populated with hall order values by code
     */
    private static void readHalls(LayoutJson halls, Map<Long, String> byId, Map<String, Integer> order) {
        for (LayoutJson hall : halls.elements()) {
            long id = hall.field("id").id();
            String code = hall.field("code").text();
            hall.field("id").require(byId.putIfAbsent(id, code) == null, "duplicate hall ID");
            hall.field("code").require(order.putIfAbsent(code, hall.field("order").positiveInt()) == null,
                    "duplicate hall code");
        }
    }

    /**
     * Reads each zone, resolves its hall references, and validates its blocks.
     *
     * @param zones the JSON array of zone definitions
     * @param halls the lookup from hall IDs to hall codes
     * @return the zone definitions indexed by code
     */
    private static Map<String, ZoneDefinition> readZones(LayoutJson zones, Map<Long, String> halls) {
        Map<String, ZoneDefinition> definitions = new LinkedHashMap<>();
        Set<Long> ids = new HashSet<>();
        Set<String> blockCodes = new HashSet<>();
        for (LayoutJson zone : zones.elements()) {
            long id = zone.field("id").id();
            zone.field("id").require(ids.add(id), "duplicate zone ID");
            String code = zone.field("code").text();
            List<String> served = new ArrayList<>();
            for (LayoutJson hall : zone.field("hallIds").elements()) {
                String hallCode = halls.get(hall.id());
                hall.require(hallCode != null, "unknown hall ID");
                hall.require(!served.contains(hallCode), "duplicate hall reference");
                served.add(hallCode);
            }
            ZoneDefinition definition = new ZoneDefinition(zone, new ParkingZone(id, code, served), blockCodes);
            zone.field("code").require(definitions.putIfAbsent(code, definition) == null, "duplicate zone code");
        }
        return definitions;
    }

    /**
     * Validates that the configured sequence matches the declared order values.
     *
     * @param order the JSON array specifying the display order
     * @param codes the configured codes and their declared order values
     * @return the validated sequence of codes
     */
    private static List<String> orderedCodes(LayoutJson order, Map<String, Integer> codes) {
        List<String> result = order.strings();
        order.require(new HashSet<>(codes.values()).size() == codes.size(), "duplicate order value");
        List<String> expected = codes.keySet().stream().sorted(Comparator.comparingInt(codes::get)).toList();
        order.require(result.equals(expected), "must list every configured code once in order");
        return result;
    }

    /**
     * Reads gate positions and validates their zone references.
     *
     * @param gates the JSON array of gate definitions
     * @param zones the valid zone codes
     * @return the gates indexed by code
     */
    private static Map<String, ParkingLayout.Gate> readGates(LayoutJson gates, Set<String> zones) {
        Map<String, ParkingLayout.Gate> result = new LinkedHashMap<>();
        Set<Long> ids = new HashSet<>();
        for (LayoutJson gate : gates.elements()) {
            long id = gate.field("id").id();
            gate.field("id").require(ids.add(id), "duplicate gate ID");
            LayoutJson position = gate.field("relativePosition");
            LayoutJson side = position.field("side");
            String sideName = side.text();
            side.require(Set.of("west", "front", "east").contains(sideName), "unknown gate side");
            String zone = position.field("nearZone").text();
            position.field("nearZone").require(zones.contains(zone), "unknown zone code");
            String code = gate.field("code").text();
            double distance = gate.field("distanceToZoneMainRoadJunctionMeters").meters(true);
            gate.field("code").require(result.putIfAbsent(code, new ParkingLayout.Gate(id, sideName, zone, distance)) == null,
                    "duplicate gate code");
        }
        return result;
    }

    /**
     * Reads a percentage map whose keys belong to the supplied enum.
     *
     * @param <E>  the enum type used for allocation keys
     * @param json the JSON configuration or fixture
     * @param type the enum class defining the supported keys
     * @return the validated percentage map
     */
    static <E extends Enum<E>> Map<E, Integer> percentages(LayoutJson json, Class<E> type) {
        Map<E, Integer> result = new EnumMap<>(type);
        json.fields().forEachRemaining(entry -> {
            String name = entry.getKey();
            E key;
            try {
                key = Enum.valueOf(type, name);
            } catch (IllegalArgumentException exception) {
                throw json.error("unknown " + type.getSimpleName() + ": " + name);
            }
            result.put(key, json.field(name).percentage());
        });
        json.require(result.values().stream().mapToInt(Integer::intValue).sum() == 100,
                "percentages must sum to 100");
        return result;
    }

    public static class ZoneDefinition {
        final ParkingZone zone;
        final int order;
        final int aisleCount;
        final int spacesPerRow;
        final boolean backToBack;
        final List<Block> blocks;

        ZoneDefinition(LayoutJson json, ParkingZone zone, Set<String> blockCodes) {
            this.zone = zone;
            order = json.field("order").positiveInt();
            LayoutJson blockLayout = json.field("blockLayout");
            aisleCount = blockLayout.field("aisleCount").positiveInt();
            spacesPerRow = blockLayout.field("spacesPerRow").positiveInt();
            LayoutJson rows = blockLayout.field("rowsPerAisle");
            rows.require(rows.positiveInt() == 2, "expected two parking rows per aisle");
            blockLayout.field("aisleOrientation").expect("east-west");
            blockLayout.field("outerParkingRowsAgainstWalls").flag();
            backToBack = blockLayout.field("adjacentAisleRowsBackToBack").flag();
            blockLayout.field("aisleEndsConnectedToInternalRoad").expectTrue();
            LayoutJson walls = json.field("walls");
            walls.field("back").flag();
            if (walls.field("front").flag()) {
                walls.field("frontRoadOpenings").expectTrue();
            } else {
                walls.field("frontRoadOpenings").flag();
            }
            LayoutJson roads = json.field("internalRoads");
            roads.field("betweenBlockRows").expectTrue();
            roads.field("betweenBlockColumns").expectTrue();

            List<Block> loaded = new ArrayList<>();
            Set<Long> positions = new HashSet<>();
            for (LayoutJson item : json.field("blocks").elements()) {
                Block block = new Block(item);
                item.field("code").require(block.code.startsWith(zone.code() + "-")
                        && block.code.length() > zone.code().length() + 1, "must start with the zone code and a hyphen");
                item.field("code").require(blockCodes.add(block.code), "duplicate block code");
                long position = ((long) block.row << 32) | block.column;
                item.require(positions.add(position), "duplicate block position");
                loaded.add(block);
            }
            loaded.sort(Comparator.comparingInt((Block block) -> block.row).thenComparingInt(block -> block.column));
            blocks = List.copyOf(loaded);
        }

        /**
         * Calculates the number of spaces generated from all blocks in the zone.
         *
         * @return the total parking capacity of the zone
         */
        int capacity() {
            return Math.multiplyExact(blocks.size(), Math.multiplyExact(aisleCount, Math.multiplyExact(2, spacesPerRow)));
        }
    }

    public static class Block {
        final String code;
        final int row;
        final int column;

        Block(LayoutJson json) {
            code = json.field("code").text();
            row = json.field("row").positiveInt();
            column = json.field("column").positiveInt();
        }
    }

    public static class LayoutGeometry {
        final double blockWidth;
        final double blockDepth;
        final double aisleWidth;
        final double roadWidth;
        final double zoneGap;
        final double junctionToEntrance;
        final double aisleToBlockWalkingExit;
        final double zoneExitToHall;

        LayoutGeometry(LayoutJson map) {
            LayoutJson geometry = map.field("geometry");
            blockWidth = geometry.field("blockWidthMeters").meters(false);
            blockDepth = geometry.field("blockDepthMeters").meters(false);
            aisleWidth = geometry.field("parkingAisleWidthMeters").meters(false);
            roadWidth = geometry.field("internalRoadWidthMeters").meters(false);
            zoneGap = geometry.field("zoneGapMeters").meters(true);
            LayoutJson sideRoads = geometry.field("zoneSideRoads");
            List<String> sides = sideRoads.strings();
            sideRoads.require(sides.size() == 2 && sides.containsAll(List.of("west", "east")),
                    "two side roads are required for dual-ended aisles");
            geometry.field("parkingSpacePlacement").expect("evenly-spaced-along-row");
            geometry.field("parkingAislePlacement").expect("centered-in-equal-depth-bands");

            LayoutJson road = map.field("mainRoad");
            road.field("orientation").expect("east-west");
            road.field("side").expect("south-of-zones");
            road.field("zoneJunctionAlignment").expect("zone-center");
            road.field("zoneVehicleEntrancePosition").expect("front-center");
            road.field("bidirectional").expectTrue();
            junctionToEntrance = road.field("junctionToZoneEntranceMeters").meters(true);

            LayoutJson walking = map.field("walkingPaths");
            walking.field("zoneExitPosition").expect("rear-center");
            walking.field("interZoneConnection").expect("straight-between-adjacent-zone-exits");
            zoneExitToHall = walking.field("zoneExitToServedHallElevatorMeters").meters(true);
            aisleToBlockWalkingExit = walking.field("northernmostAisleEntranceToBlockWalkingExitMeters").meters(true);
        }
    }
}
