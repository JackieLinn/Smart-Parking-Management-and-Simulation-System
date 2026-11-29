/*
 * Group members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

/**
 * Vehicle details and parking requirements collected at entry.
 */
public class ParkingRequest {
    private final String licensePlate;
    private final VehicleType vehicleType;
    private final Duration intendedStay;
    private final boolean needsCharging;
    private final boolean needsAccessibleSpace;
    private final boolean hasAccessiblePermit;

    /**
     * Defaults to a car with a stay under 24 hours and no special requirements.
     */
    public ParkingRequest(String licensePlate) {
        this(licensePlate, VehicleType.CAR, Duration.ofDays(1).minusMinutes(1), false, false, false);
    }

    /**
     * The permit flag comes from eligibility verification, separately from the driver's request.
     */
    public ParkingRequest(String licensePlate, VehicleType vehicleType, Duration intendedStay,
                          boolean needsCharging, boolean needsAccessibleSpace, boolean hasAccessiblePermit) {
        this.licensePlate = Objects.requireNonNull(licensePlate, "License plate is required")
                .strip().toUpperCase(Locale.ROOT);
        if (this.licensePlate.isEmpty()) {
            throw new IllegalArgumentException("License plate is required");
        }
        this.vehicleType = Objects.requireNonNull(vehicleType, "Vehicle type is required");
        this.intendedStay = Objects.requireNonNull(intendedStay, "Intended stay is required");
        if (intendedStay.isZero() || intendedStay.isNegative()) {
            throw new IllegalArgumentException("Intended stay must be positive");
        }
        this.needsCharging = needsCharging;
        this.needsAccessibleSpace = needsAccessibleSpace;
        this.hasAccessiblePermit = hasAccessiblePermit;
    }

    public String licensePlate() {
        return licensePlate;
    }

    public VehicleType vehicleType() {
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
}
