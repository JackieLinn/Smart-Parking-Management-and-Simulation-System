/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.PatrolMessage;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.repository.InMemorySecurityIncidentRepository;
import tiei.ajp.project.utils.ParkingLayoutLoader;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import static tiei.ajp.project.repository.ParkingFixtures.parking;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ConfiguredParkingFlowTest {
    private static final Instant START = Instant.parse("2026-12-06T08:00:00Z");
    private final InMemoryParkingSessionRepository sessions = new InMemoryParkingSessionRepository();
    private ParkingLayout layout;

    /**
     * Loads the bundled layout before each parking scenario.
     *
     * @throws IOException if the test fixture cannot be read or written
     */
    @BeforeEach
    void loadConfiguredAirport() throws IOException {
        layout = ParkingLayoutLoader.loadDefault();
    }

    /**
     * Verifies a full visit and reuse of a space generated from the configuration.
     */
    @Test
    void configuredSpaceSupportsTheFullParkingLifecycleAndCanBeAllocatedAgain() {
        ParkingService parking = parking(layout, sessions);
        ParkingRequest request = request("CAR-1", "H6");
        long visit = parking.reserveSpaceForRequest(request, null, START);
        long space = session(visit).spaceId();
        assertEquals("H6", session(visit).request().destinationHallCode());
        assertEquals("C", layout.positionOf(space).zoneCode());
        parking.confirmEntry(visit, START);
        parking.confirmParking(visit, space, minutes(5));

        long nextVisit = parking.reserveSpace("CAR-2", minutes(6));
        assertFalse(space == session(nextVisit).spaceId());
        parking.confirmSpaceDeparture(visit, space, minutes(120));
        long nextH6Visit = parking.reserveSpaceForRequest(request("CAR-3", "H6"), null, minutes(121));
        assertEquals(space, session(nextH6Visit).spaceId());

        parking.confirmExitArrival(visit, minutes(125));
        parking.confirmPayment(visit, minutes(125));
        parking.confirmExit(visit, minutes(126));
        assertEquals(Duration.ofMinutes(115), session(visit).billableDuration());
        assertEquals(ParkingSession.Status.EXITED, session(visit).status());
    }

    /**
     * Verifies that the destination hall selects the nearest eligible spaces and then skips reservations.
     */
    @Test
    void destinationHallSelectsTheNearestZoneAndNextClosestSpaceWhenReserved() {
        ParkingService parking = parking(layout, sessions);
        ParkingRequest toH1 = request("H1-CAR", " h1 ");
        ParkingRequest toH6 = request("H6-CAR", "H6");

        long h1Visit = parking.reserveSpaceForRequest(toH1, null, START);
        long firstH6Visit = parking.reserveSpaceForRequest(toH6, null, START);
        long secondH6Visit = parking.reserveSpaceForRequest(request("H6-CAR-2", "H6"), null, START);

        assertEquals("A", layout.positionOf(session(h1Visit).spaceId()).zoneCode());
        assertEquals("C", layout.positionOf(session(firstH6Visit).spaceId()).zoneCode());
        assertEquals("C", layout.positionOf(session(secondH6Visit).spaceId()).zoneCode());

        List<Long> closestH6Spaces = layout.spaces().stream()
                .filter(space -> space.category() == SpaceCategory.GENERAL_USE)
                .filter(space -> space.vehicleType() == VehicleType.CAR && !space.accessible())
                .sorted(Comparator.comparingDouble(space -> layout.walkingDistanceToHallMeters(space.id(), "H6")))
                .map(ParkingSpace::id)
                .limit(2)
                .toList();
        assertEquals(closestH6Spaces.get(0), session(firstH6Visit).spaceId());
        assertEquals(closestH6Spaces.get(1), session(secondH6Visit).spaceId());
    }

    /**
     * Verifies that invalid halls fail before a parking session is created.
     */
    @Test
    void rejectsAnUnknownDestinationHallWithoutCreatingASession() {
        ParkingService parking = parking(layout, sessions);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> parking.reserveSpaceForRequest(request("CAR-1", "H7"), null, START));

        assertEquals("Unknown destination hall: H7", error.getMessage());
        assertTrue(sessions.findAll().isEmpty());
    }

    /**
     * Verifies vehicle and facility eligibility against the generated inventory.
     */
    @Test
    void existingEligibilityRulesUseFeaturesFromTheGeneratedInventory() {
        ParkingService parking = parking(layout, sessions);
        ParkingRequest accessibleCar = new ParkingRequest("CAR-1", VehicleType.CAR, Duration.ofHours(2),
                true, true, true);
        ParkingRequest motorcycle = new ParkingRequest("BIKE-1", VehicleType.MOTORCYCLE, Duration.ofHours(2),
                true, false, false);
        ParkingRequest largeLongStay = new ParkingRequest("VAN-1", VehicleType.LARGE_VEHICLE, Duration.ofDays(4),
                true, false, false);

        ParkingSpace accessible = allocated(parking.reserveSpaceForRequest(accessibleCar, null, START));
        assertEquals(SpaceCategory.GENERAL_USE, accessible.category());
        assertTrue(accessible.accessible() && accessible.hasCharger());
        ParkingSpace bike = allocated(parking.reserveSpaceForRequest(motorcycle, null, START));
        assertEquals(VehicleType.MOTORCYCLE, bike.vehicleType());
        assertTrue(bike.hasCharger());
        ParkingSpace longTerm = allocated(parking.reserveSpaceForRequest(largeLongStay, null, START));
        assertEquals(SpaceCategory.LONG_TERM, longTerm.category());
        assertEquals(VehicleType.LARGE_VEHICLE, longTerm.vehicleType());
        assertTrue(longTerm.hasCharger());

        ParkingRequest unverified = new ParkingRequest("CAR-2", VehicleType.CAR, Duration.ofHours(2),
                true, true, false);
        assertThrows(IllegalArgumentException.class, () -> parking.reserveSpaceForRequest(unverified, null, START));
        assertEquals(3, sessions.findAll().size());
    }

    /**
     * Verifies cross-zone wrong parking, patrol notification, correction, and the resulting fine.
     */
    @Test
    void wrongParkingAcrossZonesUsesTheSameInventoryAndPreservesThePatrolWorkflow() {
        ParkingService parking = new ParkingService(layout, sessions, new InMemorySecurityIncidentRepository(),
                List.of(new PatrolOfficer(1, "P01", "Patrol Officer")), Duration.ofMinutes(3), new BigDecimal("50.00"));
        long visit = parking.reserveSpace("CAR-1", START);
        ParkingSpace assigned = allocated(visit);
        long observed = layout.spaces().stream().filter(space -> space.code().equals("C-04-100"))
                .findFirst().orElseThrow().id();
        parking.confirmEntry(visit, START);
        parking.confirmParking(visit, observed, minutes(1));

        SecurityIncident incident = parking.securityIncidents().getFirst();
        assertEquals(assigned.id(), incident.assignedSpaceId());
        assertEquals(observed, incident.lastWrongSpaceId());
        assertEquals("C", layout.positionOf(observed).zoneCode());
        assertEquals(1, incident.assignment().officerId());
        assertTrue(session(visit).holdsSpace());
        parking.reportPatrolMessage(incident.id(),
                new PatrolMessage(1, PatrolMessage.Type.DRIVER_NOTIFIED, "Driver notified", minutes(2)));
        parking.confirmSpaceDeparture(visit, observed, minutes(6));
        parking.confirmParking(visit, assigned.id(), minutes(7));
        assertEquals(SecurityIncident.Status.RESOLVED, incident.status());
        assertEquals(new BigDecimal("50.00"), parking.wrongParkingFineTotal(visit));

        parking.confirmSpaceDeparture(visit, assigned.id(), minutes(11));
        assertEquals(Duration.ofMinutes(9), session(visit).billableDuration());
        parking.confirmPayment(visit, minutes(12));
        parking.confirmExit(visit, minutes(13));
        assertEquals(ParkingSession.Status.EXITED, session(visit).status());
    }

    /**
     * Reads the persisted state of the test visit.
     *
     * @param visit the ID of the visit created by the test
     * @return the stored parking session
     */
    private ParkingSession session(long visit) {
        return sessions.findById(visit).orElseThrow();
    }

    /**
     * Creates a standard car request for a destination hall.
     *
     * @param plate    the registration plate
     * @param hallCode the destination hall code
     * @return the configured parking request
     */
    private static ParkingRequest request(String plate, String hallCode) {
        return new ParkingRequest(plate, VehicleType.CAR, Duration.ofHours(2), false, false, false, hallCode);
    }

    /**
     * Looks up the generated space assigned to the visit.
     *
     * @param visit the ID of the visit created by the test
     * @return the assigned space
     */
    private ParkingSpace allocated(long visit) {
        return layout.spaces().stream().filter(space -> space.id() == session(visit).spaceId())
                .findFirst().orElseThrow();
    }

    /**
     * Produces an event time relative to the test's start.
     *
     * @param minutes the number of minutes after the scenario begins
     * @return the resulting event time
     */
    private static Instant minutes(long minutes) {
        return START.plus(Duration.ofMinutes(minutes));
    }
}
