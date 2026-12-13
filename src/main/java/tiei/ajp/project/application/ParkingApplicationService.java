/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.application;

import tiei.ajp.project.dto.EntryQueueRequestDto;
import tiei.ajp.project.dto.MonthlyParkingBillDto;
import tiei.ajp.project.dto.ParkingChargeDto;
import tiei.ajp.project.dto.ParkingPenaltyDto;
import tiei.ajp.project.dto.ParkingRequestDto;
import tiei.ajp.project.dto.ParkingSessionDto;
import tiei.ajp.project.dto.ParkingUserDto;
import tiei.ajp.project.dto.PatrolMessageRequestDto;
import tiei.ajp.project.dto.SecurityIncidentDto;
import tiei.ajp.project.dto.TransportPassPaymentDto;
import tiei.ajp.project.dto.ZoneOccupancyAlertDto;
import tiei.ajp.project.dto.ZoneOccupancyDto;
import tiei.ajp.project.service.ParkingService;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/**
 * Maps presentation requests to parking operations and returns presentation-safe DTOs.
 */
public class ParkingApplicationService {
    private final ParkingService parking;

    public ParkingApplicationService(ParkingService parking) {
        this.parking = Objects.requireNonNull(parking, "Parking service is required");
    }

    /**
     * Submits a gate scan to the shared admission queue.
     *
     * @param request  the entry request data
     * @param user the identified account, or {@code null} for an occasional visit
     * @param gateCode the scanning gate code
     * @param at       the scan time
     * @return the current queue request state
     */
    public EntryQueueRequestDto requestEntryAtGate(ParkingRequestDto request, ParkingUserDto user,
                                                   String gateCode, Instant at) {
        return ParkingDtoMapper.entry(parking.requestEntryAtGate(ParkingDtoMapper.request(request),
                ParkingDtoMapper.user(user), gateCode, at));
    }

    /**
     * Performs a direct reservation for callers that do not use gate queuing.
     *
     * @param request the entry request data
     * @param user the identified account, or {@code null} for an occasional visit
     * @param at      the reservation time
     * @return the created parking session
     */
    public ParkingSessionDto reserveSpace(ParkingRequestDto request, ParkingUserDto user, Instant at) {
        long id = parking.reserveSpaceForRequest(ParkingDtoMapper.request(request), ParkingDtoMapper.user(user), at);
        return parkingSession(id);
    }

    /**
     * Lists queued and assigned gate requests in scan order.
     *
     * @return entry queue DTOs
     */
    public List<EntryQueueRequestDto> entryQueueRequests() {
        return parking.entryQueueRequests().stream().map(ParkingDtoMapper::entry).toList();
    }

    /**
     * Lists stored parking sessions as immutable DTOs.
     *
     * @return parking session DTOs
     */
    public List<ParkingSessionDto> parkingSessions() {
        return parking.parkingSessions().stream().map(ParkingDtoMapper::session).toList();
    }

    /**
     * Looks up one session as a DTO.
     *
     * @param sessionId the parking session ID
     * @return the session DTO
     */
    public ParkingSessionDto parkingSession(long sessionId) {
        return ParkingDtoMapper.session(parking.findSession(sessionId));
    }

    /**
     * Lists current zone occupancy DTOs.
     *
     * @return current zone occupancy
     */
    public List<ZoneOccupancyDto> zoneOccupancy() {
        return parking.zoneOccupancy().stream().map(ParkingDtoMapper::occupancy).toList();
    }

    /**
     * Lists active and resolved zone warning DTOs.
     *
     * @return zone occupancy alert history
     */
    public List<ZoneOccupancyAlertDto> zoneOccupancyAlerts() {
        return parking.zoneOccupancyAlerts().stream().map(ParkingDtoMapper::alert).toList();
    }

    /**
     * Lists wrong-parking incidents without exposing domain objects to a presentation layer.
     *
     * @return security incident DTOs
     */
    public List<SecurityIncidentDto> securityIncidents() {
        return parking.securityIncidents().stream().map(ParkingDtoMapper::incident).toList();
    }

    public void confirmEntry(long sessionId, Instant at) {
        parking.confirmEntry(sessionId, at);
    }

    public void confirmParking(long sessionId, long observedSpaceId, Instant at) {
        parking.confirmParking(sessionId, observedSpaceId, at);
    }

    public void confirmSpaceDeparture(long sessionId, long observedSpaceId, Instant at) {
        parking.confirmSpaceDeparture(sessionId, observedSpaceId, at);
    }

    public void confirmExitArrival(long sessionId, Instant at) {
        parking.confirmExitArrival(sessionId, at);
    }

    public void confirmPayment(long sessionId, Instant at) {
        parking.confirmPayment(sessionId, at);
    }

    public ParkingChargeDto exitCharge(long sessionId) {
        return ParkingDtoMapper.charge(parking.exitCharge(sessionId));
    }

    public MonthlyParkingBillDto monthlyBill(long userId, YearMonth month) {
        return ParkingDtoMapper.bill(parking.monthlyBill(userId, month));
    }

    public MonthlyParkingBillDto debitMonthlyBill(long userId, YearMonth month, Instant at) {
        return ParkingDtoMapper.bill(parking.debitMonthlyBill(userId, month, at));
    }

    public List<TransportPassPaymentDto> transportPassPayments() {
        return parking.transportPassPayments().stream().map(ParkingDtoMapper::passPayment).toList();
    }

    public ParkingPenaltyDto confirmAccessibleSpaceViolation(long sessionId, long spaceId, long officerId, Instant at) {
        return ParkingDtoMapper.penalty(parking.confirmAccessibleSpaceViolation(sessionId, spaceId, officerId, at));
    }

    public void checkParkingOverstays(Instant at) {
        parking.checkParkingOverstays(at);
    }

    public List<ParkingPenaltyDto> parkingPenalties(long sessionId) {
        return parking.parkingPenalties(sessionId).stream().map(ParkingDtoMapper::penalty).toList();
    }

    public void confirmExit(long sessionId, Instant at) {
        parking.confirmExit(sessionId, at);
    }

    public void reportPatrolMessage(long incidentId, PatrolMessageRequestDto request) {
        parking.reportPatrolMessage(incidentId, ParkingDtoMapper.patrolMessage(request));
    }

    public void completeOccupancyReview(long incidentId, boolean upholdFine, Instant at) {
        parking.completeOccupancyReview(incidentId, upholdFine, at);
    }

    public BigDecimal wrongParkingFineTotal(long sessionId) {
        return parking.wrongParkingFineTotal(sessionId);
    }
}
