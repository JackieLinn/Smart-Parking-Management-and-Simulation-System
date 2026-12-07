/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.time.Duration;
import java.util.Objects;

/**
 * Entry details transferred from a presentation layer to the parking application service.
 */
public class ParkingRequestDto {
    private final String licensePlate;
    private final VehicleCategory vehicleType;
    private final Duration intendedStay;
    private final boolean needsCharging;
    private final boolean needsAccessibleSpace;
    private final boolean hasAccessiblePermit;
    private final String destinationHallCode;

    public ParkingRequestDto(String licensePlate, VehicleCategory vehicleType, Duration intendedStay,
                             boolean needsCharging, boolean needsAccessibleSpace, boolean hasAccessiblePermit,
                             String destinationHallCode) {
        this.licensePlate = licensePlate;
        this.vehicleType = vehicleType;
        this.intendedStay = intendedStay;
        this.needsCharging = needsCharging;
        this.needsAccessibleSpace = needsAccessibleSpace;
        this.hasAccessiblePermit = hasAccessiblePermit;
        this.destinationHallCode = destinationHallCode;
    }

    public String licensePlate() {
        return licensePlate;
    }

    public VehicleCategory vehicleType() {
        return vehicleType;
    }

    public Duration intendedStay() {
        return intendedStay;
    }

    public boolean needsCharging() {
        return needsCharging;
    }

    public boolean needsAccessibleSpace() {
        return needsAccessibleSpace;
    }

    public boolean hasAccessiblePermit() {
        return hasAccessiblePermit;
    }

    public String destinationHallCode() {
        return destinationHallCode;
    }

    public enum VehicleCategory {CAR, MOTORCYCLE, LARGE_VEHICLE}

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ParkingRequestDto that)) return false;
        return needsCharging == that.needsCharging && needsAccessibleSpace == that.needsAccessibleSpace
                && hasAccessiblePermit == that.hasAccessiblePermit
                && Objects.equals(licensePlate, that.licensePlate) && vehicleType == that.vehicleType
                && Objects.equals(intendedStay, that.intendedStay)
                && Objects.equals(destinationHallCode, that.destinationHallCode);
    }

    @Override
    public int hashCode() {
        return Objects.hash(licensePlate, vehicleType, intendedStay, needsCharging, needsAccessibleSpace,
                hasAccessiblePermit, destinationHallCode);
    }

    @Override
    public String toString() {
        return "ParkingRequestDto[licensePlate=" + licensePlate + ", vehicleType=" + vehicleType
                + ", intendedStay=" + intendedStay + ", needsCharging=" + needsCharging
                + ", needsAccessibleSpace=" + needsAccessibleSpace + ", hasAccessiblePermit="
                + hasAccessiblePermit + ", destinationHallCode=" + destinationHallCode + "]";
    }
}
