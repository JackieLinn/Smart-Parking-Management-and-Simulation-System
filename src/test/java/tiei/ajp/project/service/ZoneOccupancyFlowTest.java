/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import org.junit.jupiter.api.Test;
import tiei.ajp.project.model.EntryQueueRequest;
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

import static tiei.ajp.project.repository.ParkingFixtures.parking;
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
        assertEquals(1, lot.parking.patrolAlerts().size());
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
        assertEquals(resolved.resolvedAt(), lot.parking.patrolAlerts().getFirst().clearedAt());

        lot.park("A-10", "H1", START.plusSeconds(22));
        List<ZoneOccupancyAlert> alerts = lot.parking.zoneOccupancyAlerts();
        assertEquals(2, alerts.size());
        assertEquals(2, lot.parking.patrolAlerts().size());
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
        assertEquals(1, lot.parking.zoneAllocationPauses().size());
        assertTrue(lot.parking.zoneAllocationPauses().getFirst().active());

        Instant divertedAt = START.plusSeconds(20);
        long diverted = lot.parking.reserveSpaceForRequest(request("DIVERTED", "H1"), null, divertedAt);
        assertEquals("B", lot.layout.positionOf(lot.session(diverted).spaceId()).zoneCode());
        lot.parking.confirmEntry(diverted, divertedAt);
        lot.parking.confirmParking(diverted, lot.session(diverted).spaceId(), divertedAt.plusSeconds(1));
        assertEquals(1, lot.occupancy("B").occupiedSpaces());

        long leaving = parkedInA.getFirst();
        lot.parking.confirmSpaceDeparture(leaving, lot.session(leaving).spaceId(), START.plusSeconds(22));
        ZoneOccupancy belowPauseThreshold = lot.occupancy("A");
        assertEquals(80.0, belowPauseThreshold.occupancyPercent());
        assertFalse(belowPauseThreshold.allocationPaused());
        assertTrue(belowPauseThreshold.warningActive());
        assertEquals(START.plusSeconds(22), lot.parking.zoneAllocationPauses().getFirst().resolvedAt());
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
        ParkingService parking = parking(List.of(new ParkingSpace(1, "A-1")), sessions);

        assertThrows(IllegalStateException.class, parking::zoneOccupancy);
        long visit = parking.reserveSpace("CAR-1", START);
        parking.confirmEntry(visit, START);
        parking.confirmParking(visit, 1, START.plusSeconds(1));
        assertEquals(ParkingSession.Status.PARKED, sessions.findById(visit).orElseThrow().status());
    }

    /**
     * Verifies the shared gate queue preserves scan order and assigns the first requests with matching spaces.
     */
    @Test
    void queuesGateScansAndAssignsTheOldestCompatibleRequestsWhenSpacesReturn() {
        TestParkingLot lot = parkingLot();
        List<Long> parkedInA = parkSpaces(lot, "A", 8);
        long preReservedOne = lot.parking.reserveSpaceForRequest(request("PRE-1", "H1"), null,
                START.plusSeconds(18));
        long preReservedTwo = lot.parking.reserveSpaceForRequest(request("PRE-2", "H1"), null,
                START.plusSeconds(19));
        lot.parking.confirmEntry(preReservedOne, START.plusSeconds(20));
        lot.parking.confirmParking(preReservedOne, lot.session(preReservedOne).spaceId(), START.plusSeconds(21));
        lot.parking.confirmEntry(preReservedTwo, START.plusSeconds(20));
        lot.parking.confirmParking(preReservedTwo, lot.session(preReservedTwo).spaceId(), START.plusSeconds(22));
        parkSpaces(lot, "B", 9, START.plusSeconds(23));

        ParkingRequest chargingRequest = new ParkingRequest("WAIT-CHARGING", VehicleType.CAR,
                Duration.ofHours(1), true, false, false, "H1");
        EntryQueueRequest first = lot.parking.requestEntryAtGate(chargingRequest, null, "G1", START.plusSeconds(42));
        EntryQueueRequest second = lot.parking.requestEntryAtGate(request("WAIT-2", "H1"), null,
                "G2", START.plusSeconds(43));
        EntryQueueRequest third = lot.parking.requestEntryAtGate(request("WAIT-3", "H1"), null,
                "G1", START.plusSeconds(44));

        assertTrue(first.waiting());
        assertTrue(second.waiting());
        assertTrue(third.waiting());
        assertEquals(List.of("G1", "G2", "G1"), lot.parking.entryQueueRequests().stream()
                .map(EntryQueueRequest::gateCode).toList());
        assertTrue(lot.sessions.findAll().stream().noneMatch(session -> session.plate().startsWith("WAIT-")));

        lot.parking.confirmSpaceDeparture(parkedInA.getFirst(), lot.session(parkedInA.getFirst()).spaceId(),
                START.plusSeconds(45));
        assertTrue(lot.parking.entryQueueRequests().stream().allMatch(EntryQueueRequest::waiting));

        lot.parking.confirmSpaceDeparture(parkedInA.get(1), lot.session(parkedInA.get(1)).spaceId(),
                START.plusSeconds(46));

        List<EntryQueueRequest> queue = lot.parking.entryQueueRequests();
        assertEquals(List.of(1L, 2L, 3L), queue.stream().map(EntryQueueRequest::id).toList());
        assertTrue(queue.getFirst().waiting());
        assertEquals(EntryQueueRequest.Status.ASSIGNED, queue.get(1).status());
        assertEquals(EntryQueueRequest.Status.ASSIGNED, queue.get(2).status());
        assertEquals("WAIT-CHARGING", queue.getFirst().request().licensePlate());
        assertEquals("A", lot.layout.positionOf(lot.session(queue.get(1).sessionId()).spaceId()).zoneCode());
        assertEquals("A", lot.layout.positionOf(lot.session(queue.get(2).sessionId()).spaceId()).zoneCode());
        assertEquals(START.plusSeconds(46), queue.get(1).assignedAt());
        assertEquals(START.plusSeconds(46), queue.get(2).assignedAt());
        assertTrue(lot.sessions.findAll().stream().noneMatch(session -> session.plate().equals("WAIT-CHARGING")));
    }

    /**
     * Verifies that duplicate waiting plates and unknown gates are rejected without adding queue entries.
     */
    @Test
    void rejectsDuplicateWaitingPlatesAndUnknownGates() {
        TestParkingLot lot = parkingLot();
        parkSpaces(lot, "A", 9);
        parkSpaces(lot, "B", 9, START.plusSeconds(20));

        EntryQueueRequest waiting = lot.parking.requestEntryAtGate(request("WAITING", "H1"), null,
                "G1", START.plusSeconds(40));
        assertTrue(waiting.waiting());
        assertThrows(IllegalStateException.class,
                () -> lot.parking.requestEntryAtGate(request(" waiting ", "H1"), null, "G2", START.plusSeconds(41)));
        assertThrows(IllegalArgumentException.class,
                () -> lot.parking.requestEntryAtGate(request("OTHER", "H1"), null, "G9", START.plusSeconds(41)));
        assertEquals(1, lot.parking.entryQueueRequests().size());
    }

    /**
     * Verifies that an available-space gate request is assigned immediately and creates its session only then.
     */
    @Test
    void assignsAnEntryRequestImmediatelyWhenACompatibleSpaceIsAvailable() {
        TestParkingLot lot = parkingLot();

        EntryQueueRequest entry = lot.parking.requestEntryAtGate(request("READY", "H1"), null,
                "g1", START);

        assertEquals(EntryQueueRequest.Status.ASSIGNED, entry.status());
        assertEquals("G1", entry.gateCode());
        assertEquals(START, entry.assignedAt());
        assertEquals(ParkingSession.Status.RESERVED, lot.session(entry.sessionId()).status());
        assertEquals(1, lot.sessions.findAll().size());
    }

    private static List<Long> parkSpaces(TestParkingLot lot, String zone, int count) {
        return parkSpaces(lot, zone, count, START);
    }

    private static List<Long> parkSpaces(TestParkingLot lot, String zone, int count, Instant firstArrival) {
        String hall = zone.equals("A") ? "H1" : "H2";
        List<Long> sessions = new ArrayList<>();
        for (int index = 1; index <= count; index++) {
            sessions.add(lot.park(zone + "-CAR-" + index, hall, firstArrival.plusSeconds(index * 2L)));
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
                Map.of("G1", new ParkingLayout.Gate(1, "front", "A", 0),
                        "G2", new ParkingLayout.Gate(2, "front", "B", 0)),
                positions, 0, 0);
        InMemoryParkingSessionRepository sessions = new InMemoryParkingSessionRepository();
        return new TestParkingLot(layout, sessions, parking(layout, sessions));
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

    private static class TestParkingLot {
        private final ParkingLayout layout;
        private final InMemoryParkingSessionRepository sessions;
        private final ParkingService parking;

        private TestParkingLot(ParkingLayout layout, InMemoryParkingSessionRepository sessions,
                               ParkingService parking) {
            this.layout = layout;
            this.sessions = sessions;
            this.parking = parking;
        }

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
