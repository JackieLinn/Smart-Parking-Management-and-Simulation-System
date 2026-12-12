/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.utils;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tiei.ajp.project.model.ParkingAisle;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.VehicleType;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ParkingLayoutLoaderTest {
    private static final String RESOURCE = "/data/parking-layout.json";
    private static final double TOLERANCE = 0.000001;

    @TempDir
    Path directory;

    @Test
    void routeUsesTheRecordedApproachAndPreservesTheDrivingDistance() throws IOException {
        var layout = ParkingLayoutLoader.loadResource("data/parking-layout-12000.json");
        boolean west = false;
        boolean east = false;
        for (var space : layout.spaces()) {
            var route = layout.drivingRoute("G1", space.id());
            assertNotNull(route);
            int index = layout.positionOf(space.id()).blockPosition() - 1;
            assertEquals(index / 10, route.row());
            assertEquals(index % 10, route.column());
            west |= route.fromWest();
            east |= !route.fromWest();
            double drawnDistance = routeLength(route.access()) + routeLength(route.insideZone());
            assertEquals(layout.drivingDistanceToSpaceMeters("G1", space.id()), drawnDistance, TOLERANCE);
            assertEquals(drawnDistance, route.distanceMeters(), TOLERANCE);
        }
        assertTrue(west);
        assertTrue(east);
    }

    private static double routeLength(List<ParkingLayout.RoutePoint> points) {
        double distance = 0;
        for (int i = 1; i < points.size(); i++) {
            var first = points.get(i - 1);
            var second = points.get(i);
            distance += Math.abs(first.x() - second.x()) + Math.abs(first.y() - second.y());
        }
        return distance;
    }

    /**
     * Verifies that generated spaces have unique codes and valid layout relationships.
     *
     * @throws IOException if the test fixture cannot be read or written
     */
    @Test
    void generatesUniqueSpaceCodesWithZoneBlockAndAisleMembership() throws IOException {
        ParkingLayout layout = ParkingLayoutLoader.loadDefault();
        assertEquals("SIM-AIRPORT-01", layout.airportCode());
        assertEquals("Simulation Airport 1", layout.airportName());
        assertEquals(List.of("H1", "H2", "H3", "H4", "H5", "H6"), layout.hallCodes());
        assertEquals(6L, layout.hallIds().get("H6"));
        assertEquals(List.of("A", "B", "C"), layout.zones().stream().map(zone -> zone.code()).toList());
        assertEquals(List.of("H3", "H4"), layout.zones().get(1).hallCodes());
        assertEquals(5, layout.gates().size());
        assertEquals("west", layout.gates().get("G1").side());
        assertEquals("C", layout.gates().get("G5").nearZone());
        assertEquals(60, layout.aisles().size());
        assertEquals(1200, layout.spaces().size());
        assertEquals(1200L, layout.spaces().stream().map(ParkingSpace::code).distinct().count());

        Map<Long, ParkingAisle> aisles = layout.aisles().stream()
                .collect(Collectors.toMap(ParkingAisle::id, Function.identity()));
        var zonesByCode = layout.zones().stream().collect(Collectors.toMap(zone -> zone.code(), zone -> zone.id()));
        for (ParkingSpace space : layout.spaces()) {
            var position = layout.positionOf(space.id());
            ParkingAisle aisle = aisles.get(space.aisleId());
            assertNotNull(aisle);
            assertEquals(zonesByCode.get(position.zoneCode()), aisle.zoneId());
            assertTrue(aisle.code().startsWith(position.blockCode() + "-"));
        }

        ParkingSpace example = named(layout, "A-02-037");
        assertEquals(137L, example.id());
        assertEquals("A-02-02", aisles.get(example.aisleId()).code());
        assertEquals(37, layout.positionOf(example.id()).blockPosition());
        assertTrue(layout.spaces().stream().collect(Collectors.groupingBy(ParkingSpace::aisleId,
                Collectors.counting())).values().stream().allMatch(count -> count == 20));
    }

    /**
     * Verifies the full category, vehicle, and facility quotas in each zone.
     *
     * @throws IOException if the test fixture cannot be read or written
     */
    @Test
    void allocatesCategoryVehicleAndFacilityQuotasIndependentlyInEveryZone() throws IOException {
        ParkingLayout layout = ParkingLayoutLoader.loadDefault();
        for (var zone : layout.zones()) {
            List<ParkingSpace> spaces = spacesIn(layout, zone.code());
            assertEquals(400, spaces.size());
            assertQuota(spaces, SpaceCategory.GENERAL_USE, VehicleType.CAR, 192, 38, 16, 4);
            assertQuota(spaces, SpaceCategory.GENERAL_USE, VehicleType.MOTORCYCLE, 48, 10, 0, 0);
            assertQuota(spaces, SpaceCategory.AIRPORT_EMPLOYEE, VehicleType.CAR, 60, 12, 4, 1);
            assertQuota(spaces, SpaceCategory.AIRLINE_STAFF, VehicleType.CAR, 40, 8, 0, 0);
            assertQuota(spaces, SpaceCategory.COMMERCIAL, VehicleType.LARGE_VEHICLE, 20, 4, 0, 0);
            assertQuota(spaces, SpaceCategory.LONG_TERM, VehicleType.CAR, 20, 4, 0, 0);
            assertQuota(spaces, SpaceCategory.LONG_TERM, VehicleType.MOTORCYCLE, 10, 2, 0, 0);
            assertQuota(spaces, SpaceCategory.LONG_TERM, VehicleType.LARGE_VEHICLE, 10, 2, 0, 0);

            // General-use car chargers reach all four blocks. Accessible spaces are in the north blocks.
            assertEquals(4L, spaces.stream().filter(space -> space.category() == SpaceCategory.GENERAL_USE
                            && space.vehicleType() == VehicleType.CAR && space.hasCharger())
                    .map(space -> layout.positionOf(space.id()).blockCode()).distinct().count());
            assertTrue(spaces.stream().filter(ParkingSpace::accessible)
                    .allMatch(space -> space.code().startsWith(zone.code() + "-01-")
                            || space.code().startsWith(zone.code() + "-02-")));
            // Each 20-space aisle is numbered west to east on each side.
            assertTrue(spaces.stream().filter(space -> space.vehicleType() == VehicleType.LARGE_VEHICLE
                            && space.hasCharger())
                    .allMatch(space -> (layout.positionOf(space.id()).blockPosition() - 1) % 10 == 0
                            || layout.positionOf(space.id()).blockPosition() % 10 == 0));
        }
    }

    /**
     * Verifies route estimates and rejection of unknown location identifiers.
     *
     * @throws IOException if the test fixture cannot be read or written
     */
    @Test
    void estimatesDrivingAndWalkingDistancesFromConfiguredDimensions() throws IOException {
        ParkingLayout layout = ParkingLayoutLoader.loadDefault();
        assertEquals(98, layout.zoneWidthMeters("A"), TOLERANCE);
        assertEquals(206, layout.zoneDepthMeters("B"), TOLERANCE);
        assertEquals(236, layout.drivingDistanceToZoneMeters("G2", "C"), TOLERANCE);
        assertEquals(75, layout.drivingDistanceToZoneMeters("G5", "C"), TOLERANCE);
        assertEquals(50, layout.walkingDistanceFromZoneExitMeters("A", "H2"), TOLERANCE);
        assertEquals(148, layout.walkingDistanceFromZoneExitMeters("A", "H4"), TOLERANCE);
        assertEquals(246, layout.walkingDistanceFromZoneExitMeters("C", "H1"), TOLERANCE);

        long southAisleFirstSpace = named(layout, "A-04-081").id();
        long southAisleSecondSpace = named(layout, "A-04-082").id();
        long previousAisleFirstSpace = named(layout, "A-04-061").id();
        assertEquals(55, layout.drivingDistanceToSpaceMeters("G2", southAisleFirstSpace), TOLERANCE);
        assertEquals(59, layout.drivingDistanceToSpaceMeters("G2", southAisleSecondSpace), TOLERANCE);
        assertEquals(75, layout.drivingDistanceToSpaceMeters("G2", previousAisleFirstSpace), TOLERANCE);
        // Five meters to the side road, 80 along it, 10 to the block exit, 106 across the
        // front block row and crossroad, then 50 from the zone exit to H1.
        assertEquals(5 + 80 + 10 + 106 + 50,
                layout.walkingDistanceToHallMeters(southAisleFirstSpace, "H1"), TOLERANCE);
        assertThrows(IllegalArgumentException.class, () -> layout.drivingDistanceToZoneMeters("missing", "A"));
        assertThrows(IllegalArgumentException.class, () -> layout.walkingDistanceFromZoneExitMeters("A", "missing"));
        assertThrows(IllegalArgumentException.class, () -> layout.positionOf(0));
    }

    /**
     * Verifies that an external layout changes capacity, dimensions, and distances.
     *
     * @throws IOException if the test fixture cannot be read or written
     */
    @Test
    void loadsExternalLayoutAndRecalculatesGeometryForNewBlockGrid() throws IOException {
        ObjectNode json = readTemplate();
        var blocks = (ArrayNode) json.at("/zones/0/blocks");
        blocks.remove(3);
        ((ObjectNode) blocks.get(2)).put("column", 3);
        json.withObject("/map/geometry").put("zoneGapMeters", 2);

        ParkingLayout layout = ParkingLayoutLoader.load(write(json));

        assertEquals(1100, layout.spaces().size());
        assertEquals(55, layout.aisles().size());
        assertEquals(300, spacesIn(layout, "A").size());
        assertEquals(60, spacesIn(layout, "A").stream().filter(ParkingSpace::hasCharger).count());
        assertEquals(15, spacesIn(layout, "A").stream().filter(ParkingSpace::accessible).count());
        assertEquals(4, spacesIn(layout, "A").stream()
                .filter(space -> space.accessible() && space.hasCharger()).count());
        assertEquals(144, layout.zoneWidthMeters("A"), TOLERANCE);
        assertEquals(123, layout.drivingDistanceToZoneMeters("G2", "B")
                - layout.drivingDistanceToZoneMeters("G2", "A"), TOLERANCE);
        assertEquals(173, layout.walkingDistanceFromZoneExitMeters("A", "H3"), TOLERANCE);
    }

    /**
     * Verifies deterministic IDs and placements after reordering block declarations.
     *
     * @throws IOException if the test fixture cannot be read or written
     */
    @Test
    void loadingIdenticalDataPreservesIdentifiersAndPlacementEvenIfBlockDeclarationsAreReordered() throws IOException {
        ObjectNode json = readTemplate();
        var blocks = (ArrayNode) json.at("/zones/0/blocks");
        blocks.insert(0, blocks.remove(3));
        ParkingLayout baseline = ParkingLayoutLoader.loadDefault();
        ParkingLayout reordered = ParkingLayoutLoader.load(write(json));

        for (int index = 0; index < baseline.spaces().size(); index++) {
            ParkingSpace expected = baseline.spaces().get(index);
            ParkingSpace actual = reordered.spaces().get(index);
            assertEquals(expected.id(), actual.id());
            assertEquals(expected.code(), actual.code());
            assertEquals(expected.aisleId(), actual.aisleId());
            assertEquals(expected.category(), actual.category());
            assertEquals(expected.vehicleType(), actual.vehicleType());
            assertEquals(expected.hasCharger(), actual.hasCharger());
            assertEquals(expected.accessible(), actual.accessible());
        }
    }

    /**
     * Verifies capacity, geometry, and facility quotas for a larger zone.
     *
     * @throws IOException if the test fixture cannot be read or written
     */
    @Test
    void supportsATenByTenZoneAndScalesItsFacilityQuotas() throws IOException {
        ObjectNode json = readTemplate();
        ArrayNode blocks = ((ObjectNode) json.at("/zones/0")).putArray("blocks");
        for (int row = 1; row <= 10; row++) {
            for (int column = 1; column <= 10; column++) {
                blocks.addObject().put("code", String.format(Locale.ROOT, "A-%02d", blocks.size() + 1))
                        .put("row", row).put("column", column);
            }
        }

        ParkingLayout layout = ParkingLayoutLoader.load(write(json));
        List<ParkingSpace> zone = spacesIn(layout, "A");

        assertEquals(10_800, layout.spaces().size());
        assertEquals(540, layout.aisles().size());
        assertEquals(10_000, zone.size());
        assertEquals(2_000, zone.stream().filter(ParkingSpace::hasCharger).count());
        assertEquals(500, zone.stream().filter(ParkingSpace::accessible).count());
        assertEquals(125, zone.stream().filter(space -> space.accessible() && space.hasCharger()).count());
        assertEquals(466, layout.zoneWidthMeters("A"), TOLERANCE);
        assertEquals(1054, layout.zoneDepthMeters("A"), TOLERANCE);
        assertEquals(332, layout.walkingDistanceFromZoneExitMeters("A", "H3"), TOLERANCE);
        assertEquals("A", layout.positionOf(named(layout, "A-100-100").id()).zoneCode());
    }

    /**
     * Verifies that block codes remain unique across the airport.
     *
     * @throws IOException if the test fixture cannot be read or written
     */
    @Test
    void rejectsBlockCodeCollisionsAcrossZones() throws IOException {
        ObjectNode json = readTemplate();
        ((ObjectNode) json.at("/zones/1")).put("code", "A-01");
        ((ObjectNode) json.at("/zones/0/blocks/0")).put("code", "A-01-01");
        ((ObjectNode) json.at("/zones/1/blocks/0")).put("code", "A-01-01");

        IOException exception = assertThrows(IOException.class, () -> ParkingLayoutLoader.load(write(json)));
        assertTrue(exception.getMessage().contains("$.zones[1].blocks[0].code: duplicate block code"));
    }

    /**
     * Verifies that the loader respects the charger placement restriction.
     *
     * @throws IOException if the test fixture cannot be read or written
     */
    @Test
    void disablesChargingBetweenBackToBackRowsWhenConfigured() throws IOException {
        ObjectNode json = readTemplate();
        json.withObject("/chargingSpaces/placementPreferences").put("allowBetweenBackToBackRows", false);
        ParkingLayout layout = ParkingLayoutLoader.load(write(json));
        assertEquals(240, layout.spaces().stream().filter(ParkingSpace::hasCharger).count());
        for (ParkingSpace space : layout.spaces()) {
            int position = layout.positionOf(space.id()).blockPosition();
            if (position > 10 && position <= 90) {
                assertFalse(space.hasCharger());
            }
        }
    }

    /**
     * Verifies that invalid values identify the source file and the failed validation.
     *
     * @param pointer slash-separated path of the field to replace
     * @param value   invalid integer to insert
     * @param message expected fragment of the error message
     * @throws IOException if the test fixture cannot be read or written
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            schemaVersion | 2 | $.schemaVersion
            spaceCategoryPercentagesPerZone/GENERAL_USE | 61 | $.spaceCategoryPercentagesPerZone
            map/geometry/blockWidthMeters | 0 | $.map.geometry.blockWidthMeters
            map/geometry/parkingAisleWidthMeters | 20 | parkingAisleWidthMeters
            zones/0/blockLayout/rowsPerAisle | 3 | rowsPerAisle
            zones/0/blocks/1/column | 1 | duplicate block position
            halls/1/id | 1 | duplicate hall ID
            gates/1/id | 1 | duplicate gate ID
            accessibleSpaces/percentagePerZone | 100 | incompatible chargingSpaces and accessibleSpaces
            """)
    void rejectsInvalidValuesWithASourceAndAUsefulLocation(String pointer, int value, String message)
            throws IOException {
        ObjectNode json = readTemplate();
        int lastSlash = pointer.lastIndexOf('/');
        ObjectNode parent = lastSlash < 0 ? json : json.withObject("/" + pointer.substring(0, lastSlash));
        parent.put(pointer.substring(lastSlash + 1), value);
        Path config = write(json);
        IOException exception = assertThrows(IOException.class, () -> ParkingLayoutLoader.load(config));
        assertTrue(exception.getMessage().contains(config.toString()));
        assertTrue(exception.getMessage().contains(message), exception.getMessage());
    }

    /**
     * Verifies rejection of broken references, missing fields, duplicate keys, and malformed JSON.
     *
     * @throws IOException if the test fixture cannot be read or written
     */
    @Test
    void rejectsBrokenReferencesMissingFieldsAndDuplicateJsonKeys() throws IOException {
        ObjectNode json = readTemplate();
        json.withObject("/gates/0/relativePosition").put("nearZone", "Z");
        assertTrue(assertThrows(IOException.class, () -> ParkingLayoutLoader.load(write(json)))
                .getMessage().contains("$.gates[0].relativePosition.nearZone"));

        ObjectNode missing = readTemplate();
        missing.remove("zones");
        assertTrue(assertThrows(IOException.class, () -> ParkingLayoutLoader.load(write(missing)))
                .getMessage().contains("$.zones"));

        Path duplicate = Files.writeString(directory.resolve("duplicate.json"), """
                {"schemaVersion": 1, "schemaVersion": 2}
                """);
        assertTrue(assertThrows(IOException.class, () -> ParkingLayoutLoader.load(duplicate))
                .getMessage().contains("Duplicate field"));

        Path invalid = Files.writeString(directory.resolve("malformed.json"), "{");
        assertThrows(IOException.class, () -> ParkingLayoutLoader.load(invalid));
    }

    /**
     * Reads the bundled JSON as an editable test fixture.
     *
     * @return the root JSON object
     * @throws IOException if the test fixture cannot be read or written
     */
    private ObjectNode readTemplate() throws IOException {
        try (InputStream stream = getClass().getResourceAsStream(RESOURCE)) {
            assertNotNull(stream);
            return (ObjectNode) new ObjectMapper().readTree(stream);
        }
    }

    /**
     * Writes a layout fixture to a temporary file.
     *
     * @param json the layout fixture to write
     * @return the path to the written fixture
     * @throws IOException if the test fixture cannot be read or written
     */
    private Path write(ObjectNode json) throws IOException {
        return Files.writeString(directory.resolve("layout.json"), json.toString());
    }

    /**
     * Finds a generated parking space by its display code.
     *
     * @param layout the generated parking layout
     * @param code   the display code of the parking space
     * @return the matching parking space
     */
    private static ParkingSpace named(ParkingLayout layout, String code) {
        return layout.spaces().stream().filter(space -> space.code().equals(code)).findFirst().orElseThrow();
    }

    /**
     * Collects the generated spaces belonging to one zone.
     *
     * @param layout   the generated parking layout
     * @param zoneCode the zone to select
     * @return the spaces generated for the given zone
     */
    private static List<ParkingSpace> spacesIn(ParkingLayout layout, String zoneCode) {
        return layout.spaces().stream().filter(space -> layout.positionOf(space.id()).zoneCode().equals(zoneCode))
                .toList();
    }

    /**
     * Checks the counts for a particular category and vehicle type.
     *
     * @param spaces     the parking spaces available to the test
     * @param category   the expected parking space category
     * @param vehicle    the expected vehicle type
     * @param total      the expected total number of matching spaces
     * @param charging   the expected number of matching spaces with a charger
     * @param accessible the expected number of matching accessible spaces
     * @param overlap    the expected number of spaces with both facilities
     */
    private static void assertQuota(List<ParkingSpace> spaces, SpaceCategory category, VehicleType vehicle,
                                    int total, int charging, int accessible, int overlap) {
        List<ParkingSpace> matching = spaces.stream()
                .filter(space -> space.category() == category && space.vehicleType() == vehicle).toList();
        assertEquals(total, matching.size(), category + "/" + vehicle);
        assertEquals(charging, matching.stream().filter(ParkingSpace::hasCharger).count());
        assertEquals(accessible, matching.stream().filter(ParkingSpace::accessible).count());
        assertEquals(overlap, matching.stream().filter(space -> space.accessible() && space.hasCharger()).count());
    }
}
