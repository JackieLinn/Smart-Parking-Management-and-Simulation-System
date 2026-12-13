/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.time.Instant;

/**
 * Records one sensor-confirmed occupancy period. Parking in another space starts a new period.
 */
public class SpaceOccupancy {
    private final long spaceId;
    private final Instant parkedAt;
    private final boolean correctlyParked;
    private Instant leftAt;
    private ParkingPenalty accessibleSpacePenalty;

    SpaceOccupancy(long spaceId, Instant parkedAt, boolean correctlyParked) {
        this.spaceId = spaceId;
        this.parkedAt = parkedAt;
        this.correctlyParked = correctlyParked;
    }

    /**
     * Records the vehicle's departure from this space.
     *
     * @param at the timestamp of the event or operation
     */
    void leave(Instant at) {
        leftAt = at;
    }

    /**
     * Identifies the space the vehicle actually occupied.
     *
     * @return the observed space ID
     */
    public long spaceId() {
        return spaceId;
    }

    /**
     * Provides the start of this occupancy period.
     *
     * @return the confirmed parking time
     */
    public Instant parkedAt() {
        return parkedAt;
    }

    /**
     * Provides the end of this occupancy period.
     *
     * @return the departure time, or {@code null} while occupied
     */
    public Instant leftAt() {
        return leftAt;
    }

    /**
     * Reports how the service classified this occupancy when it started.
     *
     * @return whether the vehicle parked in its assigned space
     */
    public boolean correctlyParked() {
        return correctlyParked;
    }

    public ParkingPenalty accessibleSpacePenalty() {
        return accessibleSpacePenalty;
    }

    /**
     * Reconstructs a recorded occupancy period and its accessibility penalty.
     *
     * @param space the affected space identifier
     * @param parked the time the vehicle occupied the space
     * @param left the time the vehicle vacated the space, or {@code null} while occupied
     * @param correct whether the vehicle parked in its assigned space
     * @param penalty the penalty linked to this occupancy or violation
     * @return the restored visit to the space
     */
    public static SpaceOccupancy restore(long space, Instant parked, Instant left, boolean correct,
                                         ParkingPenalty penalty) {
        var occupancy = new SpaceOccupancy(space, parked, correct);
        occupancy.leftAt = left;
        occupancy.accessibleSpacePenalty = penalty;
        return occupancy;
    }

    ParkingPenalty confirmAccessibleSpaceViolation(ParkingPenalty penalty) {
        if (accessibleSpacePenalty == null) {
            accessibleSpacePenalty = penalty;
        }
        return accessibleSpacePenalty;
    }
}
