/*
 * Group members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.util.Objects;

/**
 * Describes one physical parking space and the features available at it.
 */
public class ParkingSpace {
    private final long id;
    private final String code;
    private final Long aisleId;
    private final SpaceCategory category;
    private final VehicleType vehicleType;
    private final boolean hasCharger;
    private final boolean accessible;

    /**
     * Creates a standard general-use car space.
     */
    public ParkingSpace(long id, String code) {
        this(id, code, SpaceCategory.GENERAL_USE, VehicleType.CAR, false, false);
    }

    public ParkingSpace(long id, String code, SpaceCategory category, VehicleType vehicleType,
                        boolean hasCharger, boolean accessible) {
        this(id, code, null, category, vehicleType, hasCharger, accessible);
    }

    /**
     * Creates a space in a configured aisle. A null aisle ID represents a standalone space.
     */
    public ParkingSpace(long id, String code, Long aisleId, SpaceCategory category, VehicleType vehicleType,
                        boolean hasCharger, boolean accessible) {
        this.id = id;
        this.code = code;
        this.aisleId = aisleId;
        this.category = Objects.requireNonNull(category, "Space category is required");
        this.vehicleType = Objects.requireNonNull(vehicleType, "Vehicle type is required");

        if (category == SpaceCategory.GENERAL_USE && vehicleType == VehicleType.LARGE_VEHICLE) {
            throw new IllegalArgumentException("General-use spaces are for cars and motorcycles");
        }
        if (category == SpaceCategory.COMMERCIAL && vehicleType != VehicleType.LARGE_VEHICLE) {
            throw new IllegalArgumentException("Commercial spaces are for large vehicles");
        }
        if (accessible && category != SpaceCategory.GENERAL_USE && category != SpaceCategory.AIRPORT_EMPLOYEE) {
            throw new IllegalArgumentException("Accessible spaces must be general-use or airport employee spaces");
        }
        this.hasCharger = hasCharger;
        this.accessible = accessible;
    }

    public long id() {
        return id;
    }

    public String code() {
        return code;
    }

    public Long aisleId() {
        return aisleId;
    }

    public SpaceCategory category() {
        return category;
    }

    public VehicleType vehicleType() {
        return vehicleType;
    }

    public boolean hasCharger() {
        return hasCharger;
    }

    public boolean accessible() {
        return accessible;
    }
}
