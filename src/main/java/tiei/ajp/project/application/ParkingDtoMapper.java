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
import tiei.ajp.project.model.EntryQueueRequest;
import tiei.ajp.project.model.Fine;
import tiei.ajp.project.model.MonthlyParkingBill;
import tiei.ajp.project.model.ParkingCharge;
import tiei.ajp.project.model.ParkingPenalty;
import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.model.PatrolAssignment;
import tiei.ajp.project.model.PatrolMessage;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.TransportPassPayment;
import tiei.ajp.project.model.ZoneOccupancy;
import tiei.ajp.project.model.ZoneOccupancyAlert;

import java.util.List;

/**
 * Converts application-boundary DTOs to and from the existing domain model.
 */
final class ParkingDtoMapper {
    private ParkingDtoMapper() {
    }

    static ParkingRequest request(ParkingRequestDto dto) {
        return new ParkingRequest(dto.licensePlate(),
                tiei.ajp.project.model.VehicleType.valueOf(dto.vehicleType().name()), dto.intendedStay(), dto.needsCharging(),
                dto.needsAccessibleSpace(), dto.hasAccessiblePermit(), dto.destinationHallCode(),
                dto.departingFlightNumber(), dto.arrivingFlightNumber(), dto.airlineCode(),
                dto.departingFlightAt(), dto.arrivingFlight());
    }

    static ParkingUser user(ParkingUserDto dto) {
        if (dto == null || dto.type() == ParkingUserDto.AccountCategory.OCCASIONAL) {
            return null;
        }
        return new ParkingUser(dto.id(), dto.displayName(),
                tiei.ajp.project.model.UserType.valueOf(dto.type().name()));
    }

    static ParkingRequestDto request(ParkingRequest request) {
        return new ParkingRequestDto(request.licensePlate(),
                ParkingRequestDto.VehicleCategory.valueOf(request.vehicleType().name()), request.intendedStay(),
                request.needsCharging(), request.needsAccessibleSpace(), request.hasAccessiblePermit(),
                request.destinationHallCode(), request.departingFlightNumber(), request.arrivingFlightNumber(),
                request.airlineCode(), request.departingFlightAt(), request.arrivingFlight());
    }

    static ParkingUserDto user(ParkingUser user) {
        return user == null ? null : new ParkingUserDto(user.id(), user.displayName(),
                ParkingUserDto.AccountCategory.valueOf(user.type().name()));
    }

    static EntryQueueRequestDto entry(EntryQueueRequest entry) {
        return new EntryQueueRequestDto(entry.id(), request(entry.request()), user(entry.user()), entry.gateCode(),
                entry.requestedAt(), EntryQueueRequestDto.Status.valueOf(entry.status().name()),
                entry.sessionId(), entry.assignedAt());
    }

    static ParkingSessionDto session(ParkingSession session) {
        List<ParkingSessionDto.OccupancyDto> occupancies = session.occupancies().stream()
                .map(occupancy -> new ParkingSessionDto.OccupancyDto(occupancy.spaceId(), occupancy.parkedAt(),
                        occupancy.leftAt(), occupancy.correctlyParked()))
                .toList();
        return new ParkingSessionDto(session.id(), request(session.request()),
                session.userId(), ParkingUserDto.AccountCategory.valueOf(session.userType().name()), session.spaceId(),
                ParkingSessionDto.Status.valueOf(session.status().name()), session.enteredAt(),
                session.arrivedAtExit(), session.exitGateCode(), session.exitedAt(),
                session.paymentMethod(), occupancies);
    }

    static ZoneOccupancyDto occupancy(ZoneOccupancy occupancy) {
        return new ZoneOccupancyDto(occupancy.zoneCode(), occupancy.occupiedSpaces(), occupancy.capacity(),
                occupancy.occupancyPercent(), occupancy.warningActive(), occupancy.allocationPaused());
    }

    static ZoneOccupancyAlertDto alert(ZoneOccupancyAlert alert) {
        return new ZoneOccupancyAlertDto(alert.zoneCode(), alert.occupiedSpaces(), alert.capacity(),
                alert.detectedAt(), alert.resolvedAt());
    }

    static SecurityIncidentDto incident(SecurityIncident incident) {
        PatrolAssignment assignment = incident.assignment();
        SecurityIncidentDto.AssignmentDto assignmentDto = assignment == null ? null
                : new SecurityIncidentDto.AssignmentDto(assignment.officerId(), assignment.assignedAt(),
                assignment.completedAt());
        List<SecurityIncidentDto.MessageDto> messages = incident.messages().stream()
                .map(message -> new SecurityIncidentDto.MessageDto(message.officerId(),
                        PatrolMessageRequestDto.Type.valueOf(message.type().name()),
                        message.text(), message.sentAt()))
                .toList();
        Fine fine = incident.fine();
        SecurityIncidentDto.FineDto fineDto = fine == null ? null
                : new SecurityIncidentDto.FineDto(SecurityIncidentDto.FineDto.Reason.valueOf(fine.reason().name()),
                fine.amount(), fine.issuedAt());
        return new SecurityIncidentDto(incident.id(), incident.sessionId(), incident.assignedSpaceId(),
                incident.lastWrongSpaceId(), SecurityIncidentDto.Status.valueOf(incident.status().name()), incident.detectedAt(),
                incident.moveDeadline(), assignmentDto, messages, fineDto);
    }

    static PatrolMessage patrolMessage(PatrolMessageRequestDto dto) {
        return new PatrolMessage(dto.officerId(), PatrolMessage.Type.valueOf(dto.type().name()),
                dto.text(), dto.sentAt());
    }

    static ParkingChargeDto charge(ParkingCharge charge) {
        return new ParkingChargeDto(charge.currency().getCurrencyCode(), charge.duration(), charge.baseParkingFee(),
                charge.parkingFee(), charge.electronicPaymentAtExit(), charge.automaticDebitAtExit(),
                charge.monthlyParkingFee(), charge.penalties().stream().map(ParkingDtoMapper::penalty).toList());
    }

    static ParkingPenaltyDto penalty(ParkingPenalty penalty) {
        return new ParkingPenaltyDto(ParkingPenaltyDto.Type.valueOf(penalty.type().name()), penalty.amount(),
                penalty.issuedAt(), penalty.spaceId(), penalty.officerId());
    }

    static MonthlyParkingBillDto bill(MonthlyParkingBill bill) {
        return new MonthlyParkingBillDto(bill.userId(), bill.month(), bill.sessionIds(), bill.total(), bill.debitedAt());
    }

    static TransportPassPaymentDto passPayment(TransportPassPayment payment) {
        return new TransportPassPaymentDto(payment.userId(), payment.plate(), payment.month(), payment.amount(),
                payment.paidAt());
    }
}
