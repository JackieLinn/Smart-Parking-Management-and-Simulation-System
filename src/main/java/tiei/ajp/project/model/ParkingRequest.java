/*
 * Group 1 members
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

    /**
     * Provides the normalized registration plate supplied at entry.
     *
     * @return the normalized plate
     */
    public String licensePlate() {
        return licensePlate;
    }

    /**
     * Provides the vehicle type used for space matching.
     *
     * @return the requested vehicle type
     */
    public VehicleType vehicleType() {
        return vehicleType;
    }

    /**
     * Provides the duration stated on entry.
     *
     * @return the intended stay
     */
    public Duration intendedStay() {
        return intendedStay;
    }

    /**
     * Reports whether charging is required for allocation.
     *
     * @return whether the driver requested a charger
     */
    public boolean needsCharging() {
        return needsCharging;
    }

    /**
     * Reports whether an accessible space is required for allocation.
     *
     * @return whether the driver requested an accessible space
     */
    public boolean needsAccessibleSpace() {
        return needsAccessibleSpace;
    }

    /**
     * Reports whether eligibility to use accessible parking has been verified.
     *
     * @return whether the caller supplied a verified permit
     */
    public boolean hasAccessiblePermit() {
        return hasAccessiblePermit;
    }
}
