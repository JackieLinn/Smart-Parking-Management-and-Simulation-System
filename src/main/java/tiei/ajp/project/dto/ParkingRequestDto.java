/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.time.Duration;

/**
 * Entry details transferred from a presentation layer to the parking application service.
 */
public record ParkingRequestDto(String licensePlate, VehicleCategory vehicleType, Duration intendedStay,
                                boolean needsCharging, boolean needsAccessibleSpace, boolean hasAccessiblePermit,
                                String destinationHallCode) {
    public enum VehicleCategory {CAR, MOTORCYCLE, LARGE_VEHICLE}
}
