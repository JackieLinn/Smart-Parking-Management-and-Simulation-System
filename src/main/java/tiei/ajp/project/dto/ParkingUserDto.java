/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.util.Objects;

/**
 * Account information transferred with an entry request.
 */
public class ParkingUserDto {
    private final long id;
    private final String displayName;
    private final AccountCategory type;

    public ParkingUserDto(long id, String displayName, AccountCategory type) {
        this.id = id;
        this.displayName = displayName;
        this.type = type;
    }

    public long id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public AccountCategory type() {
        return type;
    }

    public enum AccountCategory {OCCASIONAL, SUBSCRIBER, AIRPORT_EMPLOYEE, AIRLINE_STAFF, TRANSPORT_OPERATOR}

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ParkingUserDto that)) return false;
        return id == that.id && Objects.equals(displayName, that.displayName) && type == that.type;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, displayName, type);
    }

    @Override
    public String toString() {
        return "ParkingUserDto[id=" + id + ", displayName=" + displayName + ", type=" + type + "]";
    }
}
