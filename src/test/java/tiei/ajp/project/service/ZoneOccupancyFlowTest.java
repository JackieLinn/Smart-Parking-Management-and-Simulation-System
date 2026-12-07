/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import org.junit.jupiter.api.Test;
import tiei.ajp.project.model.ParkingAisle;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.ParkingZone;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.model.ZoneOccupancy;
import tiei.ajp.project.model.ZoneOccupancyAlert;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ZoneOccupancyFlowTest {
    private static final Instant START = Instant.parse("2026-12-07T08:00:00Z");

    /**
     * Verifies that only actual vehicle occupancy contributes to the zone rate and that wrong parking is
     * attributed to the observed zone.
     */
    @Test
    void countsActualOccupancyInTheObservedZoneAndIgnoresReservations() {
        TestParkingLot lot = parkingLot();
        long first = lot.park("PARKED-A", "H1");
        ParkingSession assignedToA = lot.session(first);
        assertEquals("A", lot.layout.positionOf(assignedToA.spaceId()).zoneCode());

        long reservedOnly = lot.parking.reserveSpaceForRequest(request("RESERVED", "H1"), null, START);
        assertEquals(1, lot.occupancy("A").occupiedSpaces());
        assertEquals(10, lot.occupancy("A").capacity());
        assertEquals(10.0, lot.occupancy("A").occupancyPercent());

        long wrongSpace = spaceIn(lot.layout, "B", 1).id();
        lot.parking.confirmEntry(reservedOnly, START);
        lot.parking.confirmParking(reservedOnly, wrongSpace, START.plusSeconds(1));

        assertEquals(1, lot.occupancy("A").occupiedSpaces());
        assertEquals(1, lot.occupancy("B").occupiedSpaces());
        assertEquals("B", lot.layout.positionOf(lot.session(reservedOnly).lastOccupancy().spaceId()).zoneCode());
    }

    /**
     * Verifies that the 80 percent warning starts once, remains active above the threshold, and rearms after
     * occupancy falls below the threshold.
     */
    @Test
    void warnsAtEightyPercentAndCreatesANewAlertOnlyAfterRecovery() {
        TestParkingLot lot = parkingLot();
        List<Long> parked = parkSpaces(lot, "A", 7);
        ZoneOccupancy atSeventyPercent = lot.occupancy("A");
        assertEquals(70.0, atSeventyPercent.occupancyPercent());
        assertFalse(atSeventyPercent.warningActive());
        assertTrue(lot.parking.zoneOccupancyAlerts().isEmpty());

        parked.add(lot.park("A-08", "H1"));
        ZoneOccupancy atEightyPercent = lot.occupancy("A");
        assertTrue(atEightyPercent.warningActive());
        assertFalse(atEightyPercent.allocationPaused());
        assertEquals(1, lot.parking.zoneOccupancyAlerts().size());
        assertTrue(lot.parking.zoneOccupancyAlerts().getFirst().active());

        lot.park("A-09", "H1");
        assertEquals(1, lot.parking.zoneOccupancyAlerts().size());

        long firstSpace = lot.session(parked.getFirst()).spaceId();
        lot.parking.confirmSpaceDeparture(parked.getFirst(), firstSpace, START.plusSeconds(20));
        long secondSpace = lot.session(parked.get(1)).spaceId();
        lot.parking.confirmSpaceDeparture(parked.get(1), secondSpace, START.plusSeconds(21));
        ZoneOccupancy recovered = lot.occupancy("A");
        assertEquals(70.0, recovered.occupancyPercent());
        assertFalse(recovered.warningActive());
        ZoneOccupancyAlert resolved = lot.parking.zoneOccupancyAlerts().getFirst();
        assertFalse(resolved.active());
        assertEquals(START.plusSeconds(21), resolved.resolvedAt());

        lot.park("A-10", "H1", START.plusSeconds(22));
        List<ZoneOccupancyAlert> alerts = lot.parking.zoneOccupancyAlerts();
        assertEquals(2, alerts.size());
        assertFalse(alerts.getFirst().active());
        assertTrue(alerts.getLast().active());
        assertEquals("A", alerts.getLast().zoneCode());
    }

    /**
     * Verifies that 90 percent pauses allocation to that zone and that allocation resumes below 90 percent.
     */
    @Test
    void pausesAtNinetyPercentAndResumesBelowNinetyPercent() {
        TestParkingLot lot = parkingLot();
        List<Long> parkedInA = parkSpaces(lot, "A", 9);

        ZoneOccupancy fullForAllocation = lot.occupancy("A");
        assertEquals(90.0, fullForAllocation.occupancyPercent());
        assertTrue(fullForAllocation.warningActive());
        assertTrue(fullForAllocation.allocationPaused());

        long diverted = lot.parking.reserveSpaceForRequest(request("DIVERTED", "H1"), null, START);
        assertEquals("B", lot.layout.positionOf(lot.session(diverted).spaceId()).zoneCode());
        lot.parking.confirmEntry(diverted, START);
        lot.parking.confirmParking(diverted, lot.session(diverted).spaceId(), START.plusSeconds(1));
        assertEquals(1, lot.occupancy("B").occupiedSpaces());

        long leaving = parkedInA.getFirst();
        lot.parking.confirmSpaceDeparture(leaving, lot.session(leaving).spaceId(), START.plusSeconds(2));
        ZoneOccupancy belowPauseThreshold = lot.occupancy("A");
        assertEquals(80.0, belowPauseThreshold.occupancyPercent());
        assertFalse(belowPauseThreshold.allocationPaused());
        assertTrue(belowPauseThreshold.warningActive());
        assertEquals("A", lot.layout.positionOf(lot.session(lot.park("RESUMED", "H1")).spaceId()).zoneCode());
    }

    /**
     * Verifies that a request fails without creating a session when every eligible zone is paused.
     */
    @Test
    void rejectsAllocationWhenEveryEligibleZoneIsAtNinetyPercent() {
        TestParkingLot lot = parkingLot();
        parkSpaces(lot, "A", 9);
        parkSpaces(lot, "B", 9);
        int sessionsBefore = lot.sessions.findAll().size();

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> lot.parking.reserveSpaceForRequest(request("NO-SPACE", "H1"), null, START));

        assertEquals("No available parking space matches the request", error.getMessage());
        assertEquals(sessionsBefore, lot.sessions.findAll().size());
    }

    /**
     * Verifies that layouts without zone metadata keep their previous parking flow and cannot report zone rates.
     */
    @Test
    void requiresConfiguredLayoutForZoneOccupancyQueries() {
        InMemoryParkingSessionRepository sessions = new InMemoryParkingSessionRepository();
        ParkingService parking = new ParkingService(List.of(new ParkingSpace(1, "A-1")), sessions);

        assertThrows(IllegalStateException.class, parking::zoneOccupancy);
        long visit = parking.reserveSpace("CAR-1", START);
        parking.confirmEntry(visit, START);
        parking.confirmParking(visit, 1, START.plusSeconds(1));
        assertEquals(ParkingSession.Status.PARKED, sessions.findById(visit).orElseThrow().status());
    }

    private static List<Long> parkSpaces(TestParkingLot lot, String zone, int count) {
        String hall = zone.equals("A") ? "H1" : "H2";
        List<Long> sessions = new ArrayList<>();
        for (int index = 1; index <= count; index++) {
            sessions.add(lot.park(zone + "-CAR-" + index, hall, START.plusSeconds(index)));
        }
        return sessions;
    }

    private static TestParkingLot parkingLot() {
        List<ParkingZone> zones = List.of(
                new ParkingZone(1, "A", List.of("H1")),
                new ParkingZone(2, "B", List.of("H2")));
        List<ParkingAisle> aisles = List.of(new ParkingAisle(1, 1, "01"), new ParkingAisle(2, 2, "01"));
        List<ParkingSpace> spaces = new ArrayList<>();
        Map<Long, ParkingLayout.Position> positions = new LinkedHashMap<>();
        addZoneSpaces("A", 1, spaces, positions);
        addZoneSpaces("B", 2, spaces, positions);
        ParkingLayout layout = new ParkingLayout("TEST", "Test Lot", Map.of("H1", 1L, "H2", 2L), zones,
                aisles, spaces, Map.of(
                "A", new ParkingLayout.ZoneGeometry(20, 20, 0, 0),
                "B", new ParkingLayout.ZoneGeometry(20, 20, 100, 0)),
                Map.of(), positions, 0, 0);
        InMemoryParkingSessionRepository sessions = new InMemoryParkingSessionRepository();
        return new TestParkingLot(layout, sessions, new ParkingService(layout, sessions));
    }

    private static void addZoneSpaces(String zone, long aisleId, List<ParkingSpace> spaces,
                                      Map<Long, ParkingLayout.Position> positions) {
        for (int index = 1; index <= 10; index++) {
            long id = spaces.size() + 1L;
            spaces.add(new ParkingSpace(id, zone + "-" + index, aisleId, SpaceCategory.GENERAL_USE,
                    VehicleType.CAR, false, false));
            positions.put(id, new ParkingLayout.Position(zone, zone + "-01", index, 0, 0));
        }
    }

    private static ParkingSpace spaceIn(ParkingLayout layout, String zone, int ordinal) {
        return layout.spaces().stream()
                .filter(space -> layout.positionOf(space.id()).zoneCode().equals(zone))
                .skip(ordinal - 1L)
                .findFirst().orElseThrow();
    }

    private static ParkingRequest request(String plate, String hall) {
        return new ParkingRequest(plate, VehicleType.CAR, Duration.ofHours(1), false, false, false, hall);
    }

    private record TestParkingLot(ParkingLayout layout, InMemoryParkingSessionRepository sessions,
                                  ParkingService parking) {
        long park(String plate, String hall) {
            return park(plate, hall, START);
        }

        long park(String plate, String hall, Instant at) {
            long sessionId = parking.reserveSpaceForRequest(request(plate, hall), null, at);
            ParkingSession session = session(sessionId);
            parking.confirmEntry(sessionId, at);
            parking.confirmParking(sessionId, session.spaceId(), at.plusSeconds(1));
            return sessionId;
        }

        ParkingSession session(long sessionId) {
            return sessions.findById(sessionId).orElseThrow();
        }

        ZoneOccupancy occupancy(String zoneCode) {
            return parking.zoneOccupancy().stream()
                    .filter(zone -> zone.zoneCode().equals(zoneCode))
                    .findFirst().orElseThrow();
        }
    }
}
