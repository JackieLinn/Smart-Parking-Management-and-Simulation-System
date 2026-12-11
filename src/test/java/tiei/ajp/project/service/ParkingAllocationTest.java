/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingAisle;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingZone;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import tiei.ajp.project.repository.ParkingFixtures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ParkingAllocationTest {
    private static final Instant ENTRY_TIME = Instant.parse("2026-11-29T08:00:00Z");
    private static final Duration ONE_HOUR = Duration.ofHours(1);

    private final InMemoryParkingSessionRepository sessions = new InMemoryParkingSessionRepository();

    /**
     * Verifies that motorcycle allocation skips car spaces and stores the original request.
     */
    @Test
    @DisplayName("A motorcycle skips car spaces, and its request is kept for the visit")
    void matchesVehicleTypeAndStoresRequest() {
        ParkingService parking = parking(new ParkingSpace(1L, "A-1"),
                new ParkingSpace(2L, "A-2", SpaceCategory.GENERAL_USE, VehicleType.MOTORCYCLE, false, false));
        ParkingRequest request = new ParkingRequest(" bike-123 ", VehicleType.MOTORCYCLE, ONE_HOUR,
                false, false, false);

        ParkingSession session = session(parking.reserveSpaceForRequest(request, null, ENTRY_TIME));

        assertEquals(2L, session.spaceId());
        assertEquals("BIKE-123", session.plate());
        assertEquals(VehicleType.MOTORCYCLE, session.request().vehicleType());
        assertEquals(ONE_HOUR, session.request().intendedStay());
        assertEquals(UserType.OCCASIONAL, session.userType());
        assertNull(session.userId());
    }

    @Test
    @DisplayName("Flight timing chooses near or remote spaces and simultaneous arrivals spread across aisles")
    void appliesFlightTimingAndSimultaneousAisleDispersion() {
        ParkingLayout layout = routingLayout();
        assertTrue(layout.walkingDistanceToHallMeters(3, "H1")
                > layout.walkingDistanceToHallMeters(1, "H1"));
        InMemoryParkingSessionRepository nearSessions = new InMemoryParkingSessionRepository();
        ParkingService nearParking = ParkingFixtures.parking(layout, nearSessions);
        ParkingRequest imminent = new ParkingRequest("NEAR", VehicleType.CAR, ONE_HOUR, false, false, false,
                "H1", null, null, null, ENTRY_TIME.plus(30, ChronoUnit.MINUTES), false);
        nearParking.reserveSpaceForRequest(imminent, null, ENTRY_TIME);
        assertEquals(1L, nearSessions.findAll().getFirst().spaceId());

        InMemoryParkingSessionRepository farSessions = new InMemoryParkingSessionRepository();
        ParkingService farParking = ParkingFixtures.parking(layout, farSessions);
        ParkingRequest distant = new ParkingRequest("FAR", VehicleType.CAR, ONE_HOUR, false, false, false,
                "H1", null, null, null, ENTRY_TIME.plus(4, ChronoUnit.HOURS), false);
        assertEquals("H1", distant.destinationHallCode());
        assertTrue(distant.prefersFartherSpace(ENTRY_TIME));
        farParking.reserveSpaceForRequest(distant, null, ENTRY_TIME);
        assertEquals(3L, farSessions.findAll().getFirst().spaceId());

        ParkingService simultaneousParking = ParkingFixtures.parking(layout, new InMemoryParkingSessionRepository());
        long first = simultaneousParking.reserveSpaceForRequest(
                new ParkingRequest("FIRST", VehicleType.CAR, ONE_HOUR, false, false, false, "H1"), null, ENTRY_TIME);
        long second = simultaneousParking.reserveSpaceForRequest(
                new ParkingRequest("SECOND", VehicleType.CAR, ONE_HOUR, false, false, false, "H1"), null, ENTRY_TIME);
        assertEquals(1L, first);
        assertEquals(2L, second);
    }

    /**
     * Verifies that a failed charging request leaves no session and can be retried.
     */
    @Test
    @DisplayName("A failed charging request leaves no session and can be retried")
    void chargingRequestCannotUseAPlainSpace() {
        ParkingService parking = parking(new ParkingSpace(1L, "A-1"),
                new ParkingSpace(2L, "A-2", SpaceCategory.GENERAL_USE, VehicleType.CAR, true, false));
        ParkingRequest charging = new ParkingRequest("EV-123", VehicleType.CAR, ONE_HOUR, true, false, false);
        ParkingRequest nextCharging = new ParkingRequest("EV-456", VehicleType.CAR, ONE_HOUR, true, false, false);

        assertEquals(2L, session(parking.reserveSpaceForRequest(charging, null, ENTRY_TIME)).spaceId());
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> parking.reserveSpaceForRequest(nextCharging, null, ENTRY_TIME));
        assertEquals("No available parking space matches the request", failure.getMessage());
        assertEquals(1, sessions.findAll().size());
        assertEquals(1L, session(parking.reserveSpace("EV-456", ENTRY_TIME)).spaceId());
    }

    /**
     * Verifies that a combined request receives a space with both facilities.
     */
    @Test
    @DisplayName("A verified accessible charging request requires both features on the same space")
    void matchesBothAccessibleAndChargingRequirements() {
        ParkingService parking = parking(
                new ParkingSpace(1L, "A-1", SpaceCategory.GENERAL_USE, VehicleType.CAR, true, false),
                new ParkingSpace(2L, "A-2", SpaceCategory.GENERAL_USE, VehicleType.CAR, false, true),
                new ParkingSpace(3L, "A-3", SpaceCategory.GENERAL_USE, VehicleType.CAR, true, true));
        ParkingRequest request = new ParkingRequest("EV-123", VehicleType.CAR, ONE_HOUR, true, true, true);

        assertEquals(3L, session(parking.reserveSpaceForRequest(request, null, ENTRY_TIME)).spaceId());
    }

    /**
     * Verifies that accessible parking requires a verified need.
     */
    @Test
    @DisplayName("Accessible spaces are reserved for drivers with a verified need")
    void protectsAccessibleSpaces() {
        ParkingService parking = parking(
                new ParkingSpace(1L, "A-1", SpaceCategory.GENERAL_USE, VehicleType.CAR, false, true),
                new ParkingSpace(2L, "A-2"));
        ParkingRequest unverified = new ParkingRequest("CAR-123", VehicleType.CAR, ONE_HOUR, false, true, false);

        assertThrows(IllegalArgumentException.class,
                () -> parking.reserveSpaceForRequest(unverified, null, ENTRY_TIME));
        assertTrue(sessions.findAll().isEmpty());
        assertEquals(2L, session(parking.reserveSpace("CAR-123", ENTRY_TIME)).spaceId());
    }

    /**
     * Verifies that staff-only spaces require the matching user category.
     */
    @Test
    @DisplayName("Each staff-only category is exclusive to the matching account type")
    void checksStaffPermissions() {
        ParkingService parking = parking(
                new ParkingSpace(1L, "A-1", SpaceCategory.AIRPORT_EMPLOYEE, VehicleType.CAR, false, false),
                new ParkingSpace(2L, "A-2", SpaceCategory.AIRLINE_STAFF, VehicleType.CAR, false, false),
                new ParkingSpace(3L, "A-3"));
        ParkingUser subscriber = new ParkingUser(1L, "Demo Subscriber", UserType.SUBSCRIBER);
        ParkingUser airlineStaff = new ParkingUser(2L, "Demo Airline Staff", UserType.AIRLINE_STAFF);
        ParkingUser airportEmployee = new ParkingUser(3L, "Demo Airport Employee", UserType.AIRPORT_EMPLOYEE);

        assertEquals(3L, session(parking.reserveSpace("VISITOR", ENTRY_TIME)).spaceId());
        // Even when general parking is full, a subscriber cannot take a staff-only space.
        assertThrows(IllegalStateException.class, () -> parking.reserveSpace("SUBSCRIBER", subscriber, ENTRY_TIME));
        assertEquals(2L, session(parking.reserveSpace("AIRLINE", airlineStaff, ENTRY_TIME)).spaceId());
        assertEquals(1L, session(parking.reserveSpace("AIRPORT", airportEmployee, ENTRY_TIME)).spaceId());
    }

    /**
     * Verifies that the long-term rule starts after exactly three days.
     */
    @Test
    @DisplayName("Exactly three days uses regular parking, and any longer stay uses long-term parking")
    void appliesStrictLongTermThreshold() {
        ParkingService parking = parking(
                new ParkingSpace(1L, "A-1", SpaceCategory.LONG_TERM, VehicleType.CAR, false, false),
                new ParkingSpace(2L, "A-2"), new ParkingSpace(3L, "A-3"));
        Duration threshold = Duration.ofDays(3);
        ParkingRequest shortStay = new ParkingRequest("SHORT", VehicleType.CAR, threshold, false, false, false);
        ParkingRequest longStay = new ParkingRequest("LONG", VehicleType.CAR, threshold.plusSeconds(1),
                false, false, false);
        ParkingRequest anotherLongStay = new ParkingRequest("OTHER", VehicleType.CAR, threshold.plusDays(1),
                false, false, false);

        assertEquals(2L, session(parking.reserveSpaceForRequest(shortStay, null, ENTRY_TIME)).spaceId());
        assertEquals(1L, session(parking.reserveSpaceForRequest(longStay, null, ENTRY_TIME)).spaceId());
        assertThrows(IllegalStateException.class,
                () -> parking.reserveSpaceForRequest(anotherLongStay, null, ENTRY_TIME));
    }

    /**
     * Verifies that large vehicles use commercial or long-term spaces according to the stay.
     */
    @Test
    @DisplayName("A large vehicle uses commercial parking for short stays and a large long-term space for long stays")
    void allocatesLargeVehiclesByStayLength() {
        ParkingService parking = parking(
                new ParkingSpace(1L, "A-1", SpaceCategory.LONG_TERM, VehicleType.CAR, false, false),
                new ParkingSpace(2L, "A-2", SpaceCategory.LONG_TERM, VehicleType.LARGE_VEHICLE, false, false),
                new ParkingSpace(3L, "A-3", SpaceCategory.COMMERCIAL, VehicleType.LARGE_VEHICLE, false, false));
        ParkingRequest shortStay = new ParkingRequest("TRUCK-1", VehicleType.LARGE_VEHICLE,
                ONE_HOUR, false, false, false);
        ParkingRequest longStay = new ParkingRequest("TRUCK-2", VehicleType.LARGE_VEHICLE,
                Duration.ofDays(4), false, false, false);

        assertEquals(3L, session(parking.reserveSpaceForRequest(shortStay, null, ENTRY_TIME)).spaceId());
        assertEquals(2L, session(parking.reserveSpaceForRequest(longStay, null, ENTRY_TIME)).spaceId());
    }

    /**
     * Verifies the 24-hour limit for transport operator requests.
     */
    @Test
    @DisplayName("Transport operators may request up to 24 hours per visit")
    void checksTransportOperatorStayLimit() {
        ParkingService parking = parking(new ParkingSpace(1L, "A-1", SpaceCategory.COMMERCIAL,
                VehicleType.LARGE_VEHICLE, false, false));
        ParkingUser operator = new ParkingUser(1L, "Demo Shuttle Company", UserType.TRANSPORT_OPERATOR);
        ParkingRequest tooLong = new ParkingRequest("BUS-1", VehicleType.LARGE_VEHICLE,
                Duration.ofHours(24).plusSeconds(1), false, false, false);
        ParkingRequest allowed = new ParkingRequest("BUS-1", VehicleType.LARGE_VEHICLE,
                Duration.ofHours(24), false, false, false);

        assertThrows(IllegalArgumentException.class,
                () -> parking.reserveSpaceForRequest(tooLong, operator, ENTRY_TIME));
        ParkingSession session = session(parking.reserveSpaceForRequest(allowed, operator, ENTRY_TIME));
        assertEquals(1L, session.spaceId());
        assertEquals(UserType.TRANSPORT_OPERATOR, session.userType());
    }

    /**
     * Verifies that both reservation entry points share duplicate-plate protection.
     */
    @Test
    @DisplayName("The same plate cannot create a second active session through a different reservation method")
    void preservesDuplicatePlateCheckAcrossEntryPoints() {
        ParkingService parking = parking(new ParkingSpace(1L, "A-1"), new ParkingSpace(2L, "A-2"));
        parking.reserveSpace("CAR-123", ENTRY_TIME);

        assertThrows(IllegalStateException.class,
                () -> parking.reserveSpaceForRequest(new ParkingRequest(" car-123 "), null, ENTRY_TIME));
        assertEquals(1, sessions.findAll().size());
    }

    /**
     * Verifies that a request requires a plate and a positive stay.
     */
    @Test
    @DisplayName("A parking request requires a plate and a positive intended stay")
    void rejectsInvalidRequestDetails() {
        assertThrows(IllegalArgumentException.class, () -> new ParkingRequest(" "));
        assertThrows(IllegalArgumentException.class, () -> new ParkingRequest("CAR-123", VehicleType.CAR,
                Duration.ZERO, false, false, false));
        assertThrows(IllegalArgumentException.class, () -> new ParkingRequest("CAR-123", VehicleType.CAR,
                Duration.ofMinutes(-1), false, false, false));
    }

    /**
     * Verifies that a destination hall requires a layout capable of resolving its distances.
     */
    @Test
    @DisplayName("A destination hall requires a configured parking layout")
    void destinationHallRequiresConfiguredLayout() {
        ParkingService parking = parking(new ParkingSpace(1L, "A-1"));
        ParkingRequest request = new ParkingRequest("CAR-123", VehicleType.CAR, ONE_HOUR,
                false, false, false, "H1");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> parking.reserveSpaceForRequest(request, null, ENTRY_TIME));

        assertEquals("Destination hall allocation requires a configured parking layout", error.getMessage());
        assertTrue(sessions.findAll().isEmpty());
    }

    /**
     * Creates a service over the supplied fixture spaces.
     *
     * @param spaces the parking spaces available to the test
     * @return a parking service using the test repository
     */
    private ParkingService parking(ParkingSpace... spaces) {
        return ParkingFixtures.parking(List.of(spaces), sessions);
    }

    private static ParkingLayout routingLayout() {
        List<ParkingAisle> aisles = List.of(new ParkingAisle(1, 1, "A-01-01"),
                new ParkingAisle(2, 1, "A-02-01"), new ParkingAisle(3, 1, "A-03-01"));
        List<ParkingSpace> spaces = List.of(new ParkingSpace(1, "A-01", 1L, SpaceCategory.GENERAL_USE,
                        VehicleType.CAR, false, false),
                new ParkingSpace(2, "A-02", 2L, SpaceCategory.GENERAL_USE, VehicleType.CAR, false, false),
                new ParkingSpace(3, "A-03", 3L, SpaceCategory.GENERAL_USE, VehicleType.CAR, false, false));
        Map<Long, ParkingLayout.Position> positions = Map.of(
                1L, new ParkingLayout.Position("A", "A-01", 1, 10, 10),
                2L, new ParkingLayout.Position("A", "A-02", 1, 10, 20),
                3L, new ParkingLayout.Position("A", "A-03", 1, 10, 100));
        return new ParkingLayout("TEST", "Test", Map.of("H1", 1L),
                List.of(new ParkingZone(1, "A", List.of("H1"))), aisles, spaces,
                Map.of("A", new ParkingLayout.ZoneGeometry(100, 100, 50, 0)),
                Map.of(), positions, 0, 0);
    }

    /**
     * Reads a session created by the test service.
     *
     * @param sessionId the parking session ID
     * @return the stored session
     */
    private ParkingSession session(long sessionId) {
        return sessions.findById(sessionId).orElseThrow();
    }
}
