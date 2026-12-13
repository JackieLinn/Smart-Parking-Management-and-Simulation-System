/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tiei.ajp.project.model.ParkingCharge;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingPenalty;
import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.model.PatrolMessage;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.repository.InMemorySecurityIncidentRepository;
import tiei.ajp.project.utils.ParkingLayoutLoader;
import tiei.ajp.project.utils.ParkingPricingLoader;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises the parking lifecycle through payment, employee billing and transport passes.
 */
public class ParkingSettlementFlowTest {
    private static final Instant START = Instant.parse("2027-01-01T00:00:00Z");
    private static final long OFFICER_ID = 1;
    private ParkingLayout layout;
    private ParkingService parking;

    @BeforeEach
    void loadParkingService() throws IOException {
        layout = ParkingLayoutLoader.loadDefault();
        parking = new ParkingService(layout, new InMemoryParkingSessionRepository(),
                new InMemorySecurityIncidentRepository(), List.of(new PatrolOfficer(OFFICER_ID, "P1", "Patrol")),
                Duration.ofMinutes(3), ParkingPricingLoader.loadDefault());
    }

    @Test
    void configuredWrongParkingFineFlowsIntoExitPaymentWithoutADiscount() throws IOException {
        String json = ParkingPricingServiceTest.bundledJson().replace("\"WRONG_PARKING\": 50", "\"WRONG_PARKING\": 60");
        var config = ParkingPricingLoader.load(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), "test");
        parking = new ParkingService(layout, new InMemoryParkingSessionRepository(),
                new InMemorySecurityIncidentRepository(), List.of(new PatrolOfficer(OFFICER_ID, "P1", "Patrol")),
                Duration.ofMinutes(3), config);

        ParkingUser subscriber = new ParkingUser(7, "Subscriber", UserType.SUBSCRIBER);
        ParkingSession session = enter("SUB-1", subscriber, Duration.ofHours(2), START);
        long wrongSpace = layout.spaces().stream().mapToLong(ParkingSpace::id)
                .filter(id -> id != session.spaceId()).findFirst().orElseThrow();
        Instant parkedAt = START.plusSeconds(3600);
        parking.confirmParking(session.id(), wrongSpace, parkedAt);
        long incidentId = parking.securityIncidents().getFirst().id();
        parking.reportPatrolMessage(incidentId, new PatrolMessage(OFFICER_ID, PatrolMessage.Type.DRIVER_NOTIFIED,
                "Driver notified", parkedAt.plusSeconds(1)));
        Instant departAt = parkedAt.plusSeconds(3600);
        parking.confirmSpaceDeparture(session.id(), departAt);
        Instant exitAt = departAt.plusSeconds(3600);
        parking.confirmExitArrival(session.id(), exitAt);

        ParkingCharge charge = parking.exitCharge(session.id());
        assertEquals(Duration.ofHours(1), charge.duration());
        assertAmount("2", charge.baseParkingFee());
        assertAmount("1.60", charge.parkingFee());
        assertAmount("60", charge.electronicPaymentAtExit());
        assertAmount("1.60", charge.automaticDebitAtExit());
        assertAmount("60", parking.wrongParkingFineTotal(session.id()));
        assertThrows(IllegalStateException.class, () -> parking.confirmExit(session.id(), exitAt));
        parking.confirmPayment(session.id(), exitAt);
        parking.confirmExit(session.id(), exitAt);
        assertSame(session.settledCharge(), parking.exitCharge(session.id()));
        assertThrows(IllegalStateException.class, () -> parking.confirmPayment(session.id(), exitAt));
    }

    @Test
    void billsBothEmployeeTypesByExitMonthAndKeepsOverstayFinesAtTheExit() {
        ParkingUser airport = new ParkingUser(1, "Airport", UserType.AIRPORT_EMPLOYEE);
        ParkingUser airline = new ParkingUser(2, "Airline", UserType.AIRLINE_STAFF);
        YearMonth january = YearMonth.of(2027, 1);
        YearMonth february = january.plusMonths(1);

        ParkingSession first = visit("AIRPORT", airport, Duration.ofHours(2), Duration.ofHours(2), START);
        ParkingSession second = visit("AIRPORT", airport, Duration.ofDays(1), Duration.ofHours(25),
                START.plus(Duration.ofDays(2)));
        ParkingSession third = visit("AIRLINE", airline, Duration.ofDays(2), Duration.ofHours(25),
                START.plus(Duration.ofDays(2)));
        assertAmount("2", first.settledCharge().monthlyParkingFee());
        assertAmount("42", second.settledCharge().monthlyParkingFee());
        assertAmount("100", second.settledCharge().electronicPaymentAtExit());
        assertAmount("21", third.settledCharge().monthlyParkingFee());
        assertAmount("0", third.settledCharge().electronicPaymentAtExit());

        Instant februaryBegins = Instant.parse("2027-01-31T16:00:00Z");
        ParkingSession acrossMonth = visit("AIRPORT", airport, Duration.ofHours(2), Duration.ofHours(1),
                februaryBegins.minusSeconds(1200));
        var bill = parking.monthlyBill(airport.id(), january);
        assertEquals(List.of(first.id(), second.id()), bill.sessionIds());
        assertAmount("44", bill.total());
        assertNull(bill.debitedAt());
        assertAmount("21", parking.monthlyBill(airline.id(), january).total());
        assertEquals(List.of(acrossMonth.id()), parking.monthlyBill(airport.id(), february).sessionIds());
        assertThrows(IllegalArgumentException.class,
                () -> parking.debitMonthlyBill(airport.id(), january, februaryBegins.minusNanos(1)));
        assertEquals(februaryBegins, parking.debitMonthlyBill(airport.id(), january, februaryBegins).debitedAt());
        assertEquals(februaryBegins,
                parking.debitMonthlyBill(airport.id(), january, februaryBegins.plusSeconds(600)).debitedAt());
    }

    @Test
    void chargesOneTransportPassPerVehicleAndMonthAndBillsOnlyExcessHoursAndFinesAtExit() {
        ParkingUser transport = new ParkingUser(8, "Shuttle", UserType.TRANSPORT_OPERATOR);
        Duration limit = Duration.ofHours(24);
        ParkingSession included = visit("VAN-1", transport, limit, limit, START);
        ParkingSession excess = visit("VAN-1", transport, limit, limit.plusHours(1),
                START.plus(Duration.ofDays(2)));
        assertAmount("0", included.settledCharge().electronicPaymentAtExit());
        assertAmount("2", excess.settledCharge().parkingFee());
        assertAmount("102", excess.settledCharge().electronicPaymentAtExit());
        assertEquals(ParkingPenalty.Type.DECLARED_STAY_OVERRUN, excess.settledCharge().penalties().getFirst().type());

        visit("VAN-2", transport, limit, Duration.ofHours(1), START.plus(Duration.ofDays(4)));
        visit("VAN-1", transport, limit, Duration.ofHours(1), START.plus(Duration.ofDays(31)));
        var passes = parking.transportPassPayments();
        assertEquals(List.of("VAN-1", "VAN-2", "VAN-1"), passes.stream().map(pass -> pass.plate()).toList());
        assertEquals(List.of(YearMonth.of(2027, 1), YearMonth.of(2027, 1), YearMonth.of(2027, 2)),
                passes.stream().map(pass -> pass.month()).toList());
        passes.forEach(pass -> assertAmount("500", pass.amount()));
    }

    @Test
    void assessesAnAccessibleSpaceFineOnlyAfterVerificationAndOncePerOccupancy() {
        ParkingSession session = enter("CAR-1", null, Duration.ofHours(2), START);
        long accessible = layout.spaces().stream().filter(ParkingSpace::accessible).findFirst().orElseThrow().id();
        Instant observedAt = START.plusSeconds(1);
        parking.confirmParking(session.id(), accessible, observedAt);
        assertTrue(parking.parkingPenalties(session.id()).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> parking.confirmAccessibleSpaceViolation(
                session.id(), accessible, 999, observedAt));
        assertThrows(IllegalArgumentException.class, () -> parking.confirmAccessibleSpaceViolation(
                session.id(), session.spaceId(), OFFICER_ID, observedAt));
        var check = parking.accessibleSpaceChecks().getFirst();
        assertEquals(accessible, check.spaceId());
        assertFalse(check.hasPermit());
        parking.verifyAccessibleSpace(check, OFFICER_ID, observedAt);
        var fine = parking.accessibleSpaceChecks().getFirst().penalty();
        assertSame(fine, parking.confirmAccessibleSpaceViolation(session.id(), accessible, OFFICER_ID,
                observedAt.plusSeconds(1)));
        assertEquals(ParkingPenalty.Type.UNAUTHORIZED_ACCESSIBLE_SPACE_USE, fine.type());
        assertEquals(OFFICER_ID, fine.officerId());

        Instant leaving = observedAt.plusSeconds(60);
        parking.confirmSpaceDeparture(session.id(), leaving);
        assertThrows(IllegalArgumentException.class, () -> parking.verifyAccessibleSpace(check, OFFICER_ID, leaving));
        parking.confirmExitArrival(session.id(), leaving);
        var charge = parking.exitCharge(session.id());
        assertAmount("152", charge.electronicPaymentAtExit());
        assertEquals(1, charge.penalties().size());
    }

    @Test
    void appliesConfiguredAccessibleSpaceAndOverstayFinesToTheSameVisit() throws IOException {
        String json = ParkingPricingServiceTest.bundledJson()
                .replace("\"UNAUTHORIZED_ACCESSIBLE_SPACE_USE\": 150", "\"UNAUTHORIZED_ACCESSIBLE_SPACE_USE\": 125")
                .replace("\"DECLARED_STAY_OVERRUN\": 100", "\"DECLARED_STAY_OVERRUN\": 75");
        var config = ParkingPricingLoader.load(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), "test");
        parking = new ParkingService(layout, new InMemoryParkingSessionRepository(),
                new InMemorySecurityIncidentRepository(), List.of(new PatrolOfficer(OFFICER_ID, "P1", "Patrol")),
                Duration.ofMinutes(3), config);
        ParkingSession session = enter("CAR-FINES", null, Duration.ofMinutes(10), START);
        long accessible = layout.spaces().stream().filter(ParkingSpace::accessible).findFirst().orElseThrow().id();
        parking.confirmParking(session.id(), accessible, START);
        parking.confirmAccessibleSpaceViolation(session.id(), accessible, OFFICER_ID, START.plusSeconds(60));
        Instant departure = START.plusSeconds(601);
        parking.confirmSpaceDeparture(session.id(), departure);
        parking.confirmPayment(session.id(), departure);

        var charge = parking.exitCharge(session.id());
        assertEquals(List.of(ParkingPenalty.Type.UNAUTHORIZED_ACCESSIBLE_SPACE_USE,
                        ParkingPenalty.Type.DECLARED_STAY_OVERRUN),
                charge.penalties().stream().map(ParkingPenalty::type).toList());
        assertAmount("125", charge.penalties().getFirst().amount());
        assertAmount("75", charge.penalties().getLast().amount());
        assertAmount("202", charge.electronicPaymentAtExit());
    }

    @Test
    void acceptsAVerifiedAccessibleSpacePermit() {
        ParkingRequest request = new ParkingRequest("PERMIT", VehicleType.CAR, Duration.ofHours(1),
                false, true, true, "H1");
        long id = parking.reserveSpaceForRequest(request, null, START);
        long space = parking.findSession(id).spaceId();
        parking.confirmEntry(id, START);
        parking.confirmParking(id, space, START);
        assertThrows(IllegalArgumentException.class,
                () -> parking.confirmAccessibleSpaceViolation(id, space, OFFICER_ID, START));
        assertTrue(parking.parkingPenalties(id).isEmpty());
    }

    @Test
    void overstayUsesAccumulatedParkingTimeAndIsRecordedOnceAcrossChecksAndDeparture() {
        ParkingSession session = enter("CAR-2", null, Duration.ofHours(1), START);
        long wrongSpace = layout.spaces().stream().mapToLong(ParkingSpace::id)
                .filter(id -> id != session.spaceId()).findFirst().orElseThrow();
        parking.confirmParking(session.id(), wrongSpace, START);
        parking.confirmSpaceDeparture(session.id(), START.plusSeconds(1800));
        Instant reparkAt = START.plusSeconds(7200);
        parking.confirmParking(session.id(), session.spaceId(), reparkAt);
        Instant atLimit = reparkAt.plusSeconds(1800);
        parking.checkParkingOverstays(atLimit);
        assertTrue(parking.parkingPenalties(session.id()).isEmpty());
        Instant detectedAt = atLimit.plusNanos(1);
        parking.checkParkingOverstays(detectedAt);
        var notification = parking.patrolAlerts().getFirst();
        assertEquals(detectedAt, notification.key().notifiedAt());
        assertNull(notification.clearedAt());
        parking.checkParkingOverstays(atLimit.plusSeconds(2));
        Instant clearedAt = atLimit.plusSeconds(3);
        parking.confirmSpaceDeparture(session.id(), clearedAt);
        parking.reportPatrolFollowUp(notification.key(), OFFICER_ID, "Vehicle departed", clearedAt);
        var reported = parking.patrolAlerts().getFirst();
        assertEquals(clearedAt, reported.clearedAt());
        assertEquals("Vehicle departed", reported.report().notes());
        assertThrows(IllegalArgumentException.class, () ->
                parking.reportPatrolFollowUp(notification.key(), OFFICER_ID, "Duplicate", clearedAt));
        parking.confirmPayment(session.id(), atLimit.plusSeconds(4));
        var charge = parking.exitCharge(session.id());
        assertEquals(1, charge.penalties().size());
        assertEquals(detectedAt, charge.penalties().getFirst().issuedAt());
        assertAmount("104", charge.electronicPaymentAtExit());
    }

    private ParkingSession enter(String plate, ParkingUser user, Duration declared, Instant at) {
        ParkingRequest request = new ParkingRequest(plate, VehicleType.CAR, declared, false, false, false, "H1");
        long id = parking.reserveSpaceForRequest(request, user, at);
        parking.confirmEntry(id, at);
        return parking.findSession(id);
    }

    private ParkingSession visit(String plate, ParkingUser user, Duration declared, Duration actual, Instant at) {
        ParkingSession session = enter(plate, user, declared, at);
        parking.confirmParking(session.id(), session.spaceId(), at);
        Instant exitAt = at.plus(actual);
        parking.confirmSpaceDeparture(session.id(), exitAt);
        parking.confirmPayment(session.id(), exitAt);
        parking.confirmExit(session.id(), exitAt);
        return session;
    }

    private static void assertAmount(String expected, BigDecimal amount) {
        assertEquals(new BigDecimal(expected).setScale(2), amount.setScale(2));
    }
}
