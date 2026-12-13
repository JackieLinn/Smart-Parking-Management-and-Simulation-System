/*
 * Group 1 members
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
     *
     * @param id the layout identifier of the parking space
     * @param code the human-readable space code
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
     *
     * @param id the layout identifier of the parking space
     * @param code the human-readable space code
     * @param aisleId the containing aisle ID, or {@code null} for a standalone space
     * @param category the category of drivers or stays served by this space
     * @param vehicleType the vehicle class used for allocation
     * @param hasCharger whether the space has an electric vehicle charger
     * @param accessible whether the space is designated for accessible parking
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

    /**
     * Identifies the parking space in the inventory.
     *
     * @return the space ID
     */
    public long id() {
        return id;
    }

    /**
     * Provides the identifier shown to drivers and operators.
     *
     * @return the space code
     */
    public String code() {
        return code;
    }

    /**
     * Identifies the aisle that provides access to the space.
     *
     * @return the aisle ID, or {@code null} for a standalone space
     */
    public Long aisleId() {
        return aisleId;
    }

    /**
     * Provides the use category checked during allocation.
     *
     * @return the space category
     */
    public SpaceCategory category() {
        return category;
    }

    /**
     * Provides the vehicle type the space is designed for.
     *
     * @return the accepted vehicle type
     */
    public VehicleType vehicleType() {
        return vehicleType;
    }

    /**
     * Reports whether the space has a charging facility.
     *
     * @return whether charging is available
     */
    public boolean hasCharger() {
        return hasCharger;
    }

    /**
     * Reports whether the space is designated as accessible.
     *
     * @return whether the space is designated for accessible parking
     */
    public boolean accessible() {
        return accessible;
    }
}
