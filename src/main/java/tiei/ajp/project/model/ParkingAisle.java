/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.util.Objects;

/**
 * An aisle belongs to one parking zone. Its display code is local to that zone.
 */
public class ParkingAisle {
    private final long id;
    private final long zoneId;
    private final String code;

    public ParkingAisle(long id, long zoneId, String code) {
        this.id = id;
        this.zoneId = zoneId;
        this.code = Objects.requireNonNull(code, "Aisle code is required").strip();
        if (this.code.isEmpty()) {
            throw new IllegalArgumentException("Aisle code is required");
        }
    }

    /**
     * Identifies the aisle within the layout.
     *
     * @return the aisle ID
     */
    public long id() {
        return id;
    }

    /**
     * Identifies the zone containing this aisle.
     *
     * @return the parent zone ID
     */
    public long zoneId() {
        return zoneId;
    }

    /**
     * Provides the display code for the aisle.
     *
     * @return the aisle code
     */
    public String code() {
        return code;
    }
}
