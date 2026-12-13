/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import org.junit.jupiter.api.Test;
import tiei.ajp.project.device.DeviceAlert;
import tiei.ajp.project.device.SpaceDevice;
import tiei.ajp.project.model.EntryQueueRequest;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingPenalty;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.model.ParkingZone;
import tiei.ajp.project.model.PatrolMessage;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.repository.InMemorySecurityIncidentRepository;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.utils.ParkingLayoutLoader;
import tiei.ajp.project.utils.ParkingPricingLoader;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the simulated gates, cameras and space equipment through their interactions with the parking service.
 */
public class ParkingSimulationTest {
    private static final Instant START = Instant.parse("2027-01-31T12:00:00Z");
    private static final EntryTerminalInput HALL = new EntryTerminalInput("H1");
    private final SimulationClock clock = new SimulationClock(START, 60);

    @Test
    void entranceSpaceAndExitDevicesCompleteAVisitWithOnlyParkedTimeBilled() throws IOException {
        ParkingLayout layout = ParkingLayoutLoader.loadDefault();
        ParkingService parking = parkingService(layout);
        ParkingSimulation simulation = new ParkingSimulation(layout, parking, clock);
        var entrance = simulation.entrance("G1");

        var entry = arrive(entrance, " demo-1 ", HALL);
        var visit = parking.findSession(entry.sessionId());
        assertEquals("DEMO-1", visit.plate());
        assertEquals(VehicleType.CAR, visit.request().vehicleType());
        assertTrue(entrance.isOpen());
        assertThrows(IllegalStateException.class, () -> entrance.cross("DEMO-2"));
        entrance.cross("DEMO-1");
        assertFalse(entrance.isOpen());
        assertEquals(ParkingSession.Status.ENTERED, visit.status());

        clock.advanceBy(Duration.ofMinutes(1));
        var space = simulation.space(visit.spaceId());
        space.vehicleArrives("DEMO-1");
        assertEquals(ParkingSession.Status.PARKED, visit.status());
        clock.advanceBy(Duration.ofMinutes(70));
        space.vehicleDeparts("DEMO-1");
        clock.advanceBy(Duration.ofMinutes(1));

        var exit = simulation.exit("G2");
        assertEquals(visit.id(), exit.scan("DEMO-1"));
        assertEquals(visit.id(), exit.scan("DEMO-1"));
        assertEquals(Duration.ofMinutes(70), exit.charge().duration());
        assertEquals(new BigDecimal("4.00"), exit.charge().electronicPaymentAtExit());
        assertThrows(IllegalStateException.class, () -> exit.cross("DEMO-1"));
        exit.pay(SimulatedExitGate.PaymentMethod.BANK_CARD, new BigDecimal("4"), false);
        assertFalse(exit.isOpen());
        assertThrows(IllegalArgumentException.class,
                () -> exit.pay(SimulatedExitGate.PaymentMethod.MOBILE, new BigDecimal("3"), true));
        assertEquals(ParkingSession.Status.AT_EXIT, visit.status());
        exit.pay(SimulatedExitGate.PaymentMethod.SUBSCRIPTION_CARD, new BigDecimal("4"), true);
        assertTrue(exit.isOpen());
        exit.cross("DEMO-1");
        assertFalse(exit.isOpen());
        assertEquals(ParkingSession.Status.EXITED, visit.status());
    }

    @Test
    void fullParkingQueuesMultipleEntrancesAndOpensTheNextBarrierOnDeparture() {
        ParkingLayout layout = singleSpaceLayout();
        ParkingService parking = parkingService(layout);
        ParkingSimulation simulation = new ParkingSimulation(layout, parking, clock);
        var firstGate = simulation.entrance("G1");
        var secondGate = simulation.entrance("G2");

        arrive(firstGate, "FIRST", HALL);
        firstGate.cross("FIRST");
        var unit = simulation.space(1);
        unit.vehicleArrives("FIRST");
        assertTrue(arrive(secondGate, "SECOND", HALL).waiting());
        assertTrue(arrive(firstGate, "THIRD", HALL).waiting());
        assertFalse(secondGate.isOpen());
        assertFalse(firstGate.isOpen());
        assertEquals(1, parking.parkingSessions().size());

        clock.advanceBy(Duration.ofMinutes(5));
        unit.vehicleDeparts("FIRST");
        assertTrue(secondGate.isOpen());
        assertFalse(firstGate.isOpen());
        secondGate.cross("SECOND");
        unit.vehicleArrives("SECOND");
        clock.advanceBy(Duration.ofMinutes(1));
        unit.vehicleDeparts("SECOND");
        assertTrue(firstGate.isOpen());
        firstGate.cross("THIRD");
        assertEquals(ParkingSession.Status.ENTERED, parking.findActiveSessionByPlate("THIRD").status());
    }

    @Test
    void manualShutdownAndTwoDeviceFaultsEachBlockAllocationUntilCleared() {
        ParkingLayout layout = singleSpaceLayout();
        ParkingService parking = parkingService(layout);
        ParkingSimulation simulation = new ParkingSimulation(layout, parking, clock);
        var unit = simulation.space(1);
        simulation.setSpaceEnabled(1, false);
        assertFalse(unit.isEnabled());

        var gate = simulation.entrance("G1");
        assertTrue(arrive(gate, "WAIT", HALL).waiting());
        unit.fail(SpaceDevice.Component.CAMERA);
        unit.fail(SpaceDevice.Component.SENSOR);
        unit.selfTest();
        simulation.setSpaceEnabled(1, true);
        unit.repair(SpaceDevice.Component.CAMERA);
        assertFalse(gate.isOpen());
        assertTrue(parking.spaceUnavailable(1));
        assertThrows(IllegalStateException.class, () -> unit.vehicleArrives("WAIT"));

        unit.repair(SpaceDevice.Component.SENSOR);
        assertTrue(unit.isEnabled());
        assertTrue(gate.isOpen());
        assertFalse(parking.spaceUnavailable(1));
        assertEquals(List.of(SpaceDevice.Component.CAMERA, SpaceDevice.Component.SENSOR),
                simulation.alerts().stream().map(DeviceAlert::component).toList());
        gate.cross("WAIT");
        unit.vehicleArrives("WAIT");
        unit.fail(SpaceDevice.Component.SENSOR);
        assertEquals(ParkingSession.Status.PARKED, parking.findActiveSessionByPlate("WAIT").status());
        assertThrows(IllegalStateException.class, () -> unit.vehicleDeparts("WAIT"));
        unit.repair(SpaceDevice.Component.SENSOR);
        unit.vehicleDeparts("WAIT");
        assertEquals(ParkingSession.Status.LEFT_SPACE, parking.findActiveSessionByPlate("WAIT").status());
    }

    @Test
    void terminalResolvesFlightOrAirlineAndReadsTheEmployeeBadge() throws IOException {
        ParkingLayout layout = ParkingLayoutLoader.loadDefault();
        ParkingService parking = parkingService(layout);
        ParkingUser employee = new ParkingUser(70, "Airport employee", UserType.AIRPORT_EMPLOYEE);
        ParkingSimulation simulation = new ParkingSimulation(layout, parking, clock, Map.of("AB123", "H6"),
                Map.of("AB456", "H3"), Map.of("AB", "H2"), Map.of("B70", employee));
        var gate = simulation.entrance("G1");
        var departing = new EntryTerminalInput(null, "ab123", null, null, "b70",
                Duration.ofHours(2), true, true, true);
        long id = arrive(gate, "EMP", departing).sessionId();
        ParkingSession visit = parking.findSession(id);
        assertEquals("H6", visit.request().destinationHallCode());
        assertEquals(employee.id(), visit.userId());
        assertTrue(visit.request().needsCharging());
        assertTrue(visit.request().hasAccessiblePermit());
        assertEquals(Duration.ofHours(2), visit.request().intendedStay());
        assertThrows(IllegalArgumentException.class,
                () -> arrive(gate, "UNKNOWN", new EntryTerminalInput(null, "NO-FLIGHT", null, null, null,
                        null, false, false, false)));

        var arriving = new EntryTerminalInput(null, null, "AB456", null, null, null, false, false, false);
        long bike = gate.scan("BIKE", 2.2, 0.8, 1.2, arriving).sessionId();
        assertEquals("H3", parking.findSession(bike).request().destinationHallCode());
        assertEquals(VehicleType.MOTORCYCLE, parking.findSession(bike).request().vehicleType());
        var airline = new EntryTerminalInput(null, null, null, "AB", null, null, false, false, false);
        long van = gate.scan("VAN", 6, 2, 2, airline).sessionId();
        assertEquals("H2", parking.findSession(van).request().destinationHallCode());
        assertEquals(VehicleType.LARGE_VEHICLE, parking.findSession(van).request().vehicleType());

        gate.cross("EMP");
        var space = simulation.space(visit.spaceId());
        space.vehicleArrives("EMP");
        clock.advanceBy(Duration.ofHours(1));
        space.vehicleDeparts("EMP");
        var exit = simulation.exit("G1");
        exit.scan("EMP");
        exit.settleWithoutElectronicPayment();
        exit.cross("EMP");
        assertEquals(new BigDecimal("1.00"), parking.monthlyBill(employee.id(), YearMonth.of(2027, 1)).total());
    }

    @Test
    void deviceEventsReportTravelDelaysAndDriveWrongParkingAndOverstayCharges() throws IOException {
        ParkingLayout layout = ParkingLayoutLoader.loadDefault();
        ParkingService parking = parkingService(layout);
        ParkingSimulation simulation = new ParkingSimulation(layout, parking, clock);
        var entrance = simulation.entrance("G1");
        var input = new EntryTerminalInput("H1", null, null, null, null, Duration.ofMinutes(10),
                false, false, false);
        long id = arrive(entrance, "LATE", input).sessionId();
        entrance.cross("LATE");
        clock.advanceBy(Duration.ofMinutes(30));
        simulation.checkDeadlines();
        simulation.checkDeadlines();

        long assigned = parking.findSession(id).spaceId();
        long wrong = layout.spaces().stream().filter(space -> space.id() != assigned && space.accessible())
                .findFirst().orElseThrow().id();
        var unit = simulation.space(wrong);
        unit.vehicleArrives("LATE");
        var incident = parking.securityIncidents().getFirst();
        parking.reportPatrolMessage(incident.id(), new PatrolMessage(1, PatrolMessage.Type.DRIVER_NOTIFIED,
                "Driver notified", clock.instant()));
        parking.confirmAccessibleSpaceViolation(id, wrong, 1, clock.instant());
        clock.advanceBy(Duration.ofMinutes(11));
        simulation.checkDeadlines();
        unit.vehicleDeparts("LATE");
        clock.advanceBy(Duration.ofMinutes(30));
        simulation.checkDeadlines();

        var exit = simulation.exit("G1");
        exit.scan("LATE");
        assertEquals(List.of(DeviceAlert.Type.ENTRY_TRAVEL_TIMEOUT, DeviceAlert.Type.EXIT_TRAVEL_TIMEOUT),
                simulation.alerts().stream().map(DeviceAlert::type).toList());
        assertEquals(Duration.ofMinutes(11), exit.charge().duration());
        assertEquals(List.of(ParkingPenalty.Type.UNAUTHORIZED_ACCESSIBLE_SPACE_USE, ParkingPenalty.Type.WRONG_PARKING,
                        ParkingPenalty.Type.DECLARED_STAY_OVERRUN),
                exit.charge().penalties().stream().map(ParkingPenalty::type).toList());
        assertEquals(new BigDecimal("302.00"), exit.charge().electronicPaymentAtExit());
        exit.pay(SimulatedExitGate.PaymentMethod.MOBILE, new BigDecimal("302"), true);
        exit.cross("LATE");
    }

    @Test
    void recoveredSpaceDoesNotReplaceTheVehicleAlreadyClearedToCross() throws IOException {
        ParkingLayout layout = ParkingLayoutLoader.loadDefault();
        ParkingService parking = parkingService(layout);
        ParkingSimulation simulation = new ParkingSimulation(layout, parking, clock);
        var gate = simulation.entrance("G1");
        var first = parking.findSession(arrive(gate, "FIRST", HALL).sessionId());
        assertTrue(gate.isOpen());
        var faulty = simulation.space(first.spaceId());
        faulty.fail(SpaceDevice.Component.CAMERA);
        assertFalse(gate.isOpen());

        arrive(gate, "SECOND", HALL);
        assertTrue(gate.isOpen());
        faulty.repair(SpaceDevice.Component.CAMERA);
        assertThrows(IllegalStateException.class, () -> gate.cross("FIRST"));
        gate.cross("SECOND");
        assertTrue(gate.isOpen());
        gate.cross("FIRST");
        assertFalse(gate.isOpen());
    }

    private static EntryQueueRequest arrive(SimulatedEntryGate gate, String plate, EntryTerminalInput input) {
        return gate.scan(plate, 4.4, 1.8, 1.5, input);
    }

    private static ParkingService parkingService(ParkingLayout layout) {
        return new ParkingService(layout, new InMemoryParkingSessionRepository(),
                new InMemorySecurityIncidentRepository(), List.of(new PatrolOfficer(1, "P01", "Patrol")),
                Duration.ofMinutes(3), ParkingPricingLoader.loadDefault());
    }

    static ParkingLayout singleSpaceLayout() {
        return new ParkingLayout("TEST", "Test airport", Map.of("H1", 1L),
                List.of(new ParkingZone(1, "A", List.of("H1"))), List.of(), List.of(new ParkingSpace(1, "A1")),
                Map.of("A", new ParkingLayout.ZoneGeometry(20, 20, 10, 0)),
                Map.of("G1", new ParkingLayout.Gate(1, "front", "A", 0),
                        "G2", new ParkingLayout.Gate(2, "front", "A", 0)),
                Map.of(1L, new ParkingLayout.Position("A", "A-01", 1, 10, 10)), 0, 0);
    }
}
