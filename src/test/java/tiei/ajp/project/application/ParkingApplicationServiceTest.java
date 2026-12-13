/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.application;

import org.junit.jupiter.api.Test;
import tiei.ajp.project.dto.EntryQueueRequestDto;
import tiei.ajp.project.dto.ParkingRequestDto;
import tiei.ajp.project.dto.ParkingSessionDto;
import tiei.ajp.project.dto.ParkingUserDto;
import tiei.ajp.project.dto.PatrolMessageRequestDto;
import tiei.ajp.project.dto.SecurityIncidentDto;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.repository.InMemorySecurityIncidentRepository;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.utils.ParkingLayoutLoader;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static tiei.ajp.project.repository.ParkingFixtures.parking;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exercises application operations through DTOs and checks the returned parking and security data.
 */
public class ParkingApplicationServiceTest {
    private static final Instant START = Instant.parse("2026-12-07T08:00:00Z");

    /**
     * Verifies DTO input mapping, DTO queue responses, and the parking lifecycle application boundary.
     *
     * @throws IOException if the bundled layout cannot be loaded
     */
    @Test
    void mapsEntryDtosToTheParkingDomainAndReturnsSessionDtos() throws IOException {
        var layout = ParkingLayoutLoader.loadDefault();
        var parking = parking(layout, new InMemoryParkingSessionRepository());
        var application = new ParkingApplicationService(parking);
        ParkingRequestDto request = new ParkingRequestDto(" dto-car ", ParkingRequestDto.VehicleCategory.CAR, Duration.ofHours(2),
                false, false, false, " h6 ", "AX101", null, "AX", START.plusSeconds(900), false);

        EntryQueueRequestDto entry = application.requestEntryAtGate(request,
                new ParkingUserDto(42L, "Demo Subscriber", ParkingUserDto.AccountCategory.SUBSCRIBER), "g4", START);

        assertEquals(EntryQueueRequestDto.Status.ASSIGNED, entry.status());
        assertEquals("H6", entry.request().destinationHallCode());
        assertEquals("AX101", entry.request().departingFlightNumber());
        assertEquals("AX", entry.request().airlineCode());
        assertEquals(START.plusSeconds(900), entry.request().departingFlightAt());
        assertEquals("G4", entry.gateCode());
        assertEquals(42L, entry.user().id());
        ParkingSessionDto session = application.parkingSession(entry.sessionId());
        assertEquals("DTO-CAR", session.request().licensePlate());
        assertEquals("H6", session.request().destinationHallCode());
        assertEquals("AX101", session.request().departingFlightNumber());
        assertEquals(ParkingUserDto.AccountCategory.SUBSCRIBER, session.userType());
        assertEquals(ParkingSessionDto.Status.RESERVED, session.status());

        application.confirmEntry(session.id(), START);
        application.confirmParking(session.id(), session.assignedSpaceId(), START.plusSeconds(1));
        ParkingSessionDto parked = application.parkingSession(session.id());
        assertEquals(ParkingSessionDto.Status.PARKED, parked.status());
        assertEquals(1, parked.occupancies().size());
        assertTrue(parked.occupancies().getFirst().correctlyParked());
        assertEquals(1, application.parkingSessions().size());
        assertEquals(1, application.zoneOccupancy().stream()
                .mapToInt(zone -> zone.occupiedSpaces()).sum());

        application.confirmSpaceDeparture(session.id(), session.assignedSpaceId(), START.plusSeconds(2));
        application.confirmExitArrival(session.id(), START.plusSeconds(3));
        var charge = application.exitCharge(session.id());
        assertEquals("CNY", charge.currency());
        assertEquals(Duration.ofSeconds(1), charge.duration());
        assertEquals(new BigDecimal("1.60"), charge.automaticDebitAtExit());
        assertTrue(charge.penalties().isEmpty());
        application.confirmPayment(session.id(), START.plusSeconds(4));
        application.confirmExit(session.id(), START.plusSeconds(5));
        ParkingSessionDto exited = application.parkingSession(session.id());
        assertEquals("AUTOMATIC_DEBIT", exited.paymentMethod());
        assertNull(exited.exitGateCode());
    }

    /**
     * Verifies that wrong-parking business data is projected into a presentation DTO.
     *
     * @throws IOException if the bundled layout cannot be loaded
     */
    @Test
    void mapsWrongParkingIncidentsToDtosWithoutReturningDomainEntities() throws IOException {
        var layout = ParkingLayoutLoader.loadDefault();
        var sessions = new InMemoryParkingSessionRepository();
        var incidents = new InMemorySecurityIncidentRepository();
        var parking = new ParkingService(layout, sessions, incidents,
                List.of(new PatrolOfficer(1, "P01", "Patrol Officer")),
                Duration.ofMinutes(3), new BigDecimal("50.00"));
        var application = new ParkingApplicationService(parking);
        ParkingRequestDto request = new ParkingRequestDto("WRONG-CAR", ParkingRequestDto.VehicleCategory.CAR,
                Duration.ofHours(1), false, false, false, "H1");
        EntryQueueRequestDto entry = application.requestEntryAtGate(request, null, "G1", START);
        ParkingSessionDto session = application.parkingSession(entry.sessionId());
        long wrongSpace = layout.spaces().stream()
                .filter(space -> !layout.positionOf(space.id()).zoneCode().equals("A"))
                .findFirst().orElseThrow().id();

        application.confirmEntry(session.id(), START);
        application.confirmParking(session.id(), wrongSpace, START.plusSeconds(1));
        SecurityIncidentDto incident = application.securityIncidents().getFirst();

        assertEquals(session.id(), incident.sessionId());
        assertEquals(wrongSpace, incident.lastWrongSpaceId());
        assertEquals(SecurityIncidentDto.Status.ASSIGNED, incident.status());
        assertEquals(1L, incident.assignment().officerId());
        assertTrue(incident.messages().isEmpty());
        assertNull(incident.fine());

        application.reportPatrolMessage(incident.id(), new PatrolMessageRequestDto(1,
                PatrolMessageRequestDto.Type.DRIVER_NOTIFIED, "Driver notified", START.plusSeconds(2)));
        SecurityIncidentDto notified = application.securityIncidents().getFirst();
        assertEquals(SecurityIncidentDto.Status.NOTIFIED, notified.status());
        assertEquals(1, notified.messages().size());
    }
}
