/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import java.time.Duration;
import java.util.Objects;

import tiei.ajp.project.model.VehicleType;

/**
 * Defines the terminal input and vehicle dimensions for one generated traffic category.
 */
public class TrafficVehicleProfile {
    private final String code;
    private final int sharePercent;
    private final String platePrefix;
    private final double lengthMeters;
    private final double widthMeters;
    private final double heightMeters;
    private final String hall;
    private final String departingFlight;
    private final String arrivingFlight;
    private final String airline;
    private final String badge;
    private final int minStayMinutes;
    private final int maxStayMinutes;
    private final Integer declaredStayMinutes;
    private final boolean needsCharging;
    private final boolean needsAccessibleSpace;
    private final boolean verifiedAccessiblePermit;
    private final int wrongParkingPercent;
    private final int accessibleViolationPercent;
    private final int entryDelayPercent;
    private final int entryDelaySeconds;
    private final int exitDelayPercent;
    private final int exitDelaySeconds;
    private final int cameraFaultPercent;
    private final int sensorFaultPercent;
    private final int deviceFaultAfterSeconds;
    private final int deviceFaultDurationSeconds;

    public TrafficVehicleProfile(String code, int sharePercent, String platePrefix,
                                 double lengthMeters, double widthMeters, double heightMeters,
                                 String hall, String departingFlight, String arrivingFlight,
                                 String airline, String badge, int minStayMinutes, int maxStayMinutes,
                                 Integer declaredStayMinutes,
                                 boolean needsCharging, boolean needsAccessibleSpace,
                                 boolean verifiedAccessiblePermit, int wrongParkingPercent,
                                 int accessibleViolationPercent, int entryDelayPercent, int entryDelaySeconds,
                                 int exitDelayPercent, int exitDelaySeconds, int cameraFaultPercent,
                                 int sensorFaultPercent, int deviceFaultAfterSeconds,
                                 int deviceFaultDurationSeconds) {
        this.code = Objects.requireNonNull(code);
        this.sharePercent = sharePercent;
        this.platePrefix = Objects.requireNonNull(platePrefix);
        this.lengthMeters = lengthMeters;
        this.widthMeters = widthMeters;
        this.heightMeters = heightMeters;
        this.hall = hall;
        this.departingFlight = departingFlight;
        this.arrivingFlight = arrivingFlight;
        this.airline = airline;
        this.badge = badge;
        this.minStayMinutes = minStayMinutes;
        this.maxStayMinutes = maxStayMinutes;
        this.declaredStayMinutes = declaredStayMinutes;
        this.needsCharging = needsCharging;
        this.needsAccessibleSpace = needsAccessibleSpace;
        this.verifiedAccessiblePermit = verifiedAccessiblePermit;
        this.wrongParkingPercent = wrongParkingPercent;
        this.accessibleViolationPercent = accessibleViolationPercent;
        this.entryDelayPercent = entryDelayPercent;
        this.entryDelaySeconds = entryDelaySeconds;
        this.exitDelayPercent = exitDelayPercent;
        this.exitDelaySeconds = exitDelaySeconds;
        this.cameraFaultPercent = cameraFaultPercent;
        this.sensorFaultPercent = sensorFaultPercent;
        this.deviceFaultAfterSeconds = deviceFaultAfterSeconds;
        this.deviceFaultDurationSeconds = deviceFaultDurationSeconds;
        validate();
    }

    private void validate() {
        if (code.isBlank() || platePrefix.isBlank() || sharePercent <= 0 || sharePercent > 100
                || !Double.isFinite(lengthMeters) || !Double.isFinite(widthMeters) || !Double.isFinite(heightMeters)
                || lengthMeters <= 0 || widthMeters <= 0 || heightMeters <= 0
                || minStayMinutes <= 0 || maxStayMinutes < minStayMinutes
                || declaredStayMinutes != null && declaredStayMinutes <= 0
                || verifiedAccessiblePermit && !needsAccessibleSpace
                || !percentage(wrongParkingPercent) || !percentage(accessibleViolationPercent)
                || !percentage(entryDelayPercent) || !percentage(exitDelayPercent)
                || !percentage(cameraFaultPercent) || !percentage(sensorFaultPercent)
                || entryDelaySeconds < 0 || exitDelaySeconds < 0 || deviceFaultAfterSeconds < 0
                || deviceFaultDurationSeconds < 0
                || entryDelayPercent > 0 && entryDelaySeconds == 0
                || exitDelayPercent > 0 && exitDelaySeconds == 0
                || ((cameraFaultPercent > 0 || sensorFaultPercent > 0)
                && deviceFaultDurationSeconds == 0)) {
            throw new IllegalArgumentException("Invalid traffic vehicle profile: " + code);
        }
        int destinations = present(hall) + present(departingFlight) + present(arrivingFlight) + present(airline);
        if (destinations == 0) {
            throw new IllegalArgumentException("A traffic profile must specify a destination source: " + code);
        }
    }

    private static boolean percentage(int value) {
        return value >= 0 && value <= 100;
    }

    private static int present(String value) {
        return value == null || value.isBlank() ? 0 : 1;
    }

    public String code() {
        return code;
    }

    public int sharePercent() {
        return sharePercent;
    }

    public String platePrefix() {
        return platePrefix;
    }

    public double lengthMeters() {
        return lengthMeters;
    }

    public double widthMeters() {
        return widthMeters;
    }

    public double heightMeters() {
        return heightMeters;
    }

    public String hall() {
        return hall;
    }

    public String departingFlight() {
        return departingFlight;
    }

    public String arrivingFlight() {
        return arrivingFlight;
    }

    public String airline() {
        return airline;
    }

    public String badge() {
        return badge;
    }

    public int minStayMinutes() {
        return minStayMinutes;
    }

    public int maxStayMinutes() {
        return maxStayMinutes;
    }

    public Integer declaredStayMinutes() {
        return declaredStayMinutes;
    }

    public boolean needsCharging() {
        return needsCharging;
    }

    public boolean needsAccessibleSpace() {
        return needsAccessibleSpace;
    }

    public boolean verifiedAccessiblePermit() {
        return verifiedAccessiblePermit;
    }

    public int wrongParkingPercent() {
        return wrongParkingPercent;
    }

    public int accessibleViolationPercent() {
        return accessibleViolationPercent;
    }

    public int entryDelayPercent() {
        return entryDelayPercent;
    }

    public int entryDelaySeconds() {
        return entryDelaySeconds;
    }

    public int exitDelayPercent() {
        return exitDelayPercent;
    }

    public int exitDelaySeconds() {
        return exitDelaySeconds;
    }

    public int cameraFaultPercent() {
        return cameraFaultPercent;
    }

    public int sensorFaultPercent() {
        return sensorFaultPercent;
    }

    public int deviceFaultAfterSeconds() {
        return deviceFaultAfterSeconds;
    }

    public int deviceFaultDurationSeconds() {
        return deviceFaultDurationSeconds;
    }

    public VehicleType vehicleType() {
        if (lengthMeters > 5.5 || widthMeters > 2.2 || heightMeters > 2.2) return VehicleType.LARGE_VEHICLE;
        return widthMeters <= 1.1 && lengthMeters <= 3 ? VehicleType.MOTORCYCLE : VehicleType.CAR;
    }

    public Duration randomStay(java.util.random.RandomGenerator random) {
        return Duration.ofMinutes(random.nextLong(minStayMinutes, (long) maxStayMinutes + 1));
    }

    TrafficConfiguration.Profile configuration() {
        return new TrafficConfiguration.Profile(minStayMinutes, maxStayMinutes,
                declaredStayMinutes == null ? 0 : declaredStayMinutes, wrongParkingPercent, accessibleViolationPercent,
                entryDelayPercent, entryDelaySeconds, exitDelayPercent, exitDelaySeconds,
                cameraFaultPercent, sensorFaultPercent, deviceFaultAfterSeconds, deviceFaultDurationSeconds);
    }

    TrafficVehicleProfile configured(TrafficConfiguration.Profile profile) {
        if (verifiedAccessiblePermit && profile.accessibleViolation() > 0) {
            throw new IllegalArgumentException("A verified accessibility permit cannot produce an accessibility violation: " + code);
        }
        return new TrafficVehicleProfile(code, sharePercent, platePrefix, lengthMeters, widthMeters, heightMeters,
                hall, departingFlight, arrivingFlight, airline, badge, profile.minStay(), profile.maxStay(),
                profile.declaredStay() == 0 ? null : profile.declaredStay(), needsCharging, needsAccessibleSpace,
                verifiedAccessiblePermit, profile.wrongParking(), profile.accessibleViolation(), profile.entryDelay(),
                profile.entryDelaySeconds(), profile.exitDelay(), profile.exitDelaySeconds(), profile.cameraFault(),
                profile.sensorFault(), profile.faultAfterSeconds(), profile.faultDurationSeconds());
    }

    boolean acceptsHallOverride() {
        return departingFlight == null && arrivingFlight == null && airline == null;
    }

    public EntryTerminalInput terminalInput(Duration stay, java.time.Instant departingFlightAt,
                                            boolean arrivalTrip) {
        return terminalInput(stay, departingFlightAt, arrivalTrip, null);
    }

    EntryTerminalInput terminalInput(Duration stay, java.time.Instant departingFlightAt,
                                     boolean arrivalTrip, String hallOverride) {
        Duration declared = declaredStayMinutes == null ? stay : Duration.ofMinutes(declaredStayMinutes);
        String destination = hallOverride != null && acceptsHallOverride() ? hallOverride : hall;
        return new EntryTerminalInput(destination, departingFlight, arrivingFlight, airline, badge, declared,
                needsCharging, needsAccessibleSpace, verifiedAccessiblePermit, departingFlightAt, arrivalTrip);
    }
}
