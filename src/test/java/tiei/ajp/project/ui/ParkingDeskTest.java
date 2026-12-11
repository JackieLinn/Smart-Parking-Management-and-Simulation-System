/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tiei.ajp.project.model.ParkingAisle;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.ParkingZone;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.simulation.TrafficSettings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

public class ParkingDeskTest {
    @Test
    void bundledLayoutMatchesTheInventoryUsedForHallBasedAllocation() {
        var desk = ParkingDesk.load(settings("data/parking-layout.json"), null);
        var layout = desk.service.parkingLayout();
        assertEquals(List.of("A", "B", "C"), List.copyOf(desk.zoneHalls.keySet()));
        assertEquals(List.of("H1", "H2", "H3", "H4", "H5", "H6"), desk.hallCodes);
        assertEquals(layout.spaces(), desk.spaces);
        assertEquals(1200, desk.spaces.size());
        assertEquals(60, layout.aisles().size());
        assertEquals("A-01", desk.block(1));
        assertEquals("A-01-01", desk.lane(1));
        assertEquals("A-01-001", desk.space(1).code());
        assertThrows(IllegalArgumentException.class, () -> desk.space(Long.MAX_VALUE));

        var now = desk.now();
        var request = new ParkingRequest("TEST-H6", VehicleType.CAR, Duration.ofHours(1),
                false, false, false, "H6");
        long sessionId = desk.service.reserveSpaceForRequest(request, null, now);
        long assigned = desk.service.findSession(sessionId).spaceId();
        assertEquals("C", desk.zone(assigned));
        assertTrue(desk.block(assigned).startsWith("C-"));
        desk.service.confirmEntry(sessionId, now);
        desk.service.confirmParking(sessionId, assigned, now);
        var data = OverviewData.read(desk);
        var occupied = data.spaces().stream().filter(space -> space.spot().id() == assigned).findFirst().orElseThrow();
        assertSame(desk.space(assigned), occupied.spot());
        assertEquals(OverviewData.Status.OCCUPIED, occupied.status());
        assertEquals("TEST-H6", occupied.actual().plate());
        assertEquals(1, data.zoneOccupancy().stream().filter(zone -> zone.zoneCode().equals("C"))
                .findFirst().orElseThrow().occupiedSpaces());
    }

    @Test
    void layoutOverrideUsesJsonWithTheConfiguredHallCodes(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("custom-layout.json");
        try (var input = getClass().getResourceAsStream("/data/parking-layout.json")) {
            assertNotNull(input);
            String json = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            Files.writeString(file, json.replace("\"H1\"", "\"NEW-HALL\""));
        }
        var desk = ParkingDesk.load(settings("data/parking-layout-12000.json"), file.toString());
        assertEquals("NEW-HALL", desk.hallCodes.getFirst());
        assertEquals(List.of("NEW-HALL", "H2"), desk.zoneHalls.get("A"));
        assertEquals(desk.hallCodes, desk.service.parkingLayout().hallCodes());
    }

    @Test
    void loadsTheSelectedTwelveThousandSpaceLayout() {
        var desk = ParkingDesk.load(settings("data/parking-layout-12000.json"), null);
        assertEquals(12000, desk.spaces.size());
    }

    private static TrafficSettings settings(String layout) {
        Properties properties = new Properties();
        properties.setProperty("layout", layout);
        properties.setProperty("scenario", "traffic/short.properties");
        properties.setProperty("timeScale", "60");
        return TrafficSettings.fromScenario(properties, TrafficSettings.class::getResourceAsStream);
    }

    @Test
    void serviceLayoutSuppliesHallOrderAndSupportsNonconsecutiveSpaceIds() {
        ParkingZone zone = new ParkingZone(5, "North", List.of("NEW-HALL"));
        ParkingAisle aisle = new ParkingAisle(3, zone.id(), "North-02-01");
        ParkingSpace space = new ParkingSpace(42, "North-02-007", aisle.id(), SpaceCategory.GENERAL_USE,
                VehicleType.CAR, true, false);
        ParkingLayout layout = new ParkingLayout("TEST", "Airport", Map.of("NEW-HALL", 1L), List.of(zone),
                List.of(aisle), List.of(space), Map.of("North", new ParkingLayout.ZoneGeometry(20, 20, 10, 0)),
                Map.of(), Map.of(42L, new ParkingLayout.Position("North", "North-02", 7, 10, 10)), 0, 0);
        ParkingDesk desk = new ParkingDesk(new ParkingService(layout, new InMemoryParkingSessionRepository()), 60);

        assertEquals(List.of("NEW-HALL"), desk.hallCodes);
        assertEquals("North", desk.zone(42));
        assertEquals("North-02", desk.block(42));
        assertEquals(aisle.code(), desk.lane(42));
        assertSame(space, desk.space(42));
    }

    static ParkingDesk smallLayout(int lanesInA, int spacesPerLane) {
        List<ParkingZone> zones = List.of(new ParkingZone(1, "A", List.of("H1", "H2")),
                new ParkingZone(2, "B", List.of("H3")));
        Map<String, Long> halls = new LinkedHashMap<>();
        halls.put("H1", 1L);
        halls.put("H2", 2L);
        halls.put("H3", 3L);
        Map<String, ParkingLayout.ZoneGeometry> geometry = Map.of(
                "A", new ParkingLayout.ZoneGeometry(20, 20, 10, 0),
                "B", new ParkingLayout.ZoneGeometry(20, 20, 30, 0));
        List<ParkingAisle> aisles = new ArrayList<>();
        List<ParkingSpace> spaces = new ArrayList<>();
        Map<Long, ParkingLayout.Position> positions = new LinkedHashMap<>();
        for (ParkingZone zone : zones) {
            int laneCount = zone.code().equals("A") ? lanesInA : 1;
            for (int lane = 1; lane <= laneCount; lane++) {
                String block = zone.code() + "-0" + lane;
                long aisleId = aisles.size() + 1L;
                aisles.add(new ParkingAisle(aisleId, zone.id(), block + "-01"));
                for (int number = 1; number <= spacesPerLane; number++) {
                    long id = spaces.size() + 1L;
                    spaces.add(new ParkingSpace(id, block + "-00" + number, aisleId,
                            SpaceCategory.GENERAL_USE, VehicleType.CAR, false, false));
                    positions.put(id, new ParkingLayout.Position(zone.code(), block, number, 10, 10));
                }
            }
        }
        ParkingLayout layout = new ParkingLayout("TEST", "Airport", halls, zones, aisles, spaces, geometry,
                Map.of(), positions, 0, 0);
        return new ParkingDesk(new ParkingService(layout, new InMemoryParkingSessionRepository()), 60);
    }
}
