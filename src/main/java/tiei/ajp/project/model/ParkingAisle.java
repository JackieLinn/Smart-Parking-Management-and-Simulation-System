/*
 * Group members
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

    public long id() {
        return id;
    }

    public long zoneId() {
        return zoneId;
    }

    public String code() {
        return code;
    }
}
