/*
 * Group members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.util.List;
import java.util.Objects;

/**
 * A parking zone and the airport halls it serves.
 */
public class ParkingZone {
    private final long id;
    private final String code;
    private final List<String> hallCodes;

    public ParkingZone(long id, String code, List<String> hallCodes) {
        this.id = id;
        this.code = Objects.requireNonNull(code, "Zone code is required").strip();
        this.hallCodes = List.copyOf(hallCodes);
        if (this.code.isEmpty()) {
            throw new IllegalArgumentException("Zone code is required");
        }
        if (this.hallCodes.isEmpty() || this.hallCodes.stream().anyMatch(String::isBlank)) {
            throw new IllegalArgumentException("A zone must serve at least one hall with a valid code");
        }
    }

    public long id() {
        return id;
    }

    public String code() {
        return code;
    }

    public List<String> hallCodes() {
        return hallCodes;
    }
}
