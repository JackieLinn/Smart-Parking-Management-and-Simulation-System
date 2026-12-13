/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.time.Duration;
import java.time.Instant;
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
    private final String destinationHallCode;
    private final String departingFlightNumber;
    private final String arrivingFlightNumber;
    private final String airlineCode;
    private final Instant departingFlightAt;
    private final boolean arrivingFlight;

    /**
     * Defaults to a car with a stay under 24 hours and no special requirements.
     *
     * @param licensePlate the vehicle registration plate
     */
    public ParkingRequest(String licensePlate) {
        this(licensePlate, VehicleType.CAR, Duration.ofDays(1).minusMinutes(1), false, false, false, null);
    }

    /**
     * The permit flag comes from eligibility verification, separately from the driver's request.
     *
     * @param licensePlate the vehicle registration plate
     * @param vehicleType the vehicle class used for allocation
     * @param intendedStay the declared parking duration
     * @param needsCharging whether the vehicle requires a charger
     * @param needsAccessibleSpace whether the driver requests an accessible space
     * @param hasAccessiblePermit whether the driver's accessible parking permit is verified
     */
    public ParkingRequest(String licensePlate, VehicleType vehicleType, Duration intendedStay,
                          boolean needsCharging, boolean needsAccessibleSpace, boolean hasAccessiblePermit) {
        this(licensePlate, vehicleType, intendedStay, needsCharging, needsAccessibleSpace, hasAccessiblePermit, null);
    }

    /**
     * Creates an entry request with an optional destination hall for space allocation.
     *
     * @param licensePlate         the vehicle's registration plate
     * @param vehicleType          the vehicle type used for space matching
     * @param intendedStay         the expected parking duration
     * @param needsCharging        whether the vehicle needs a charging space
     * @param needsAccessibleSpace whether the vehicle needs an accessible space
     * @param hasAccessiblePermit  whether the accessible-space permit has been verified
     * @param destinationHallCode  the destination hall code, or {@code null} when not supplied
     */
    public ParkingRequest(String licensePlate, VehicleType vehicleType, Duration intendedStay,
                          boolean needsCharging, boolean needsAccessibleSpace, boolean hasAccessiblePermit,
                          String destinationHallCode) {
        this(licensePlate, vehicleType, intendedStay, needsCharging, needsAccessibleSpace, hasAccessiblePermit,
                destinationHallCode, null, null, null, null, false);
    }

    public ParkingRequest(String licensePlate, VehicleType vehicleType, Duration intendedStay,
                          boolean needsCharging, boolean needsAccessibleSpace, boolean hasAccessiblePermit,
                          String destinationHallCode, Instant departingFlightAt, boolean arrivingFlight) {
        this(licensePlate, vehicleType, intendedStay, needsCharging, needsAccessibleSpace, hasAccessiblePermit,
                destinationHallCode, null, null, null, departingFlightAt, arrivingFlight);
    }

    public ParkingRequest(String licensePlate, VehicleType vehicleType, Duration intendedStay,
                          boolean needsCharging, boolean needsAccessibleSpace, boolean hasAccessiblePermit,
                          String destinationHallCode, String departingFlightNumber, String arrivingFlightNumber,
                          String airlineCode, Instant departingFlightAt, boolean arrivingFlight) {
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
        this.destinationHallCode = destinationHallCode == null || destinationHallCode.isBlank()
                ? null : destinationHallCode.strip().toUpperCase(Locale.ROOT);
        this.departingFlightNumber = normalizeCode(departingFlightNumber);
        this.arrivingFlightNumber = normalizeCode(arrivingFlightNumber);
        this.airlineCode = normalizeCode(airlineCode);
        this.departingFlightAt = departingFlightAt;
        this.arrivingFlight = arrivingFlight;
    }

    private static String normalizeCode(String value) {
        return value == null || value.isBlank() ? null : value.strip().toUpperCase(Locale.ROOT);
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

    /**
     * Provides the normalized destination hall, if one was supplied.
     *
     * @return the destination hall code, or {@code null} when absent
     */
    public String destinationHallCode() {
        return destinationHallCode;
    }

    public boolean prefersFartherSpace(Instant at) {
        return arrivingFlight || departingFlightAt != null
                && Duration.between(at, departingFlightAt).compareTo(Duration.ofMinutes(90)) > 0;
    }

    public String departingFlightNumber() {
        return departingFlightNumber;
    }

    public String arrivingFlightNumber() {
        return arrivingFlightNumber;
    }

    public String airlineCode() {
        return airlineCode;
    }

    public Instant departingFlightAt() {
        return departingFlightAt;
    }

    public boolean arrivingFlight() {
        return arrivingFlight;
    }
}
