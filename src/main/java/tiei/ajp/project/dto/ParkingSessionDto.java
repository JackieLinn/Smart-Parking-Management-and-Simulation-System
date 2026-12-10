/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Parking-session data returned to a presentation layer without exposing the mutable domain entity.
 */
public class ParkingSessionDto {
    private final long id;
    private final ParkingRequestDto request;
    private final Long userId;
    private final ParkingUserDto.AccountCategory userType;
    private final long assignedSpaceId;
    private final Status status;
    private final Instant enteredAt;
    private final Instant arrivedAtExit;
    private final String exitGateCode;
    private final Instant exitedAt;
    private final String paymentMethod;
    private final List<OccupancyDto> occupancies;

    public enum Status {RESERVED, ENTERED, PARKED, LEFT_SPACE, AT_EXIT, PAID, EXITED}

    public ParkingSessionDto(long id, ParkingRequestDto request, Long userId,
                             ParkingUserDto.AccountCategory userType, long assignedSpaceId, Status status,
                             Instant enteredAt, Instant arrivedAtExit, Instant exitedAt,
                             List<OccupancyDto> occupancies) {
        this(id, request, userId, userType, assignedSpaceId, status, enteredAt, arrivedAtExit,
                null, exitedAt, null, occupancies);
    }

    public ParkingSessionDto(long id, ParkingRequestDto request, Long userId,
                             ParkingUserDto.AccountCategory userType, long assignedSpaceId, Status status,
                             Instant enteredAt, Instant arrivedAtExit, String exitGateCode, Instant exitedAt,
                             String paymentMethod, List<OccupancyDto> occupancies) {
        this.id = id;
        this.request = request;
        this.userId = userId;
        this.userType = userType;
        this.assignedSpaceId = assignedSpaceId;
        this.status = status;
        this.enteredAt = enteredAt;
        this.arrivedAtExit = arrivedAtExit;
        this.exitGateCode = exitGateCode;
        this.exitedAt = exitedAt;
        this.paymentMethod = paymentMethod;
        this.occupancies = List.copyOf(occupancies);
    }

    public long id() {
        return id;
    }

    public ParkingRequestDto request() {
        return request;
    }

    public Long userId() {
        return userId;
    }

    public ParkingUserDto.AccountCategory userType() {
        return userType;
    }

    public long assignedSpaceId() {
        return assignedSpaceId;
    }

    public Status status() {
        return status;
    }

    public Instant enteredAt() {
        return enteredAt;
    }

    public Instant arrivedAtExit() {
        return arrivedAtExit;
    }

    public String exitGateCode() {
        return exitGateCode;
    }

    public Instant exitedAt() {
        return exitedAt;
    }

    public String paymentMethod() {
        return paymentMethod;
    }

    public List<OccupancyDto> occupancies() {
        return occupancies;
    }

    /**
     * Actual parking period reported for one space.
     */
    public static class OccupancyDto {
        private final long spaceId;
        private final Instant parkedAt;
        private final Instant leftAt;
        private final boolean correctlyParked;

        /**
         * Creates a snapshot of one actual parking period.
         *
         * @param spaceId         the observed space ID
         * @param parkedAt        the time parking began
         * @param leftAt          the time the vehicle left, or {@code null} while it remains parked
         * @param correctlyParked whether this was the assigned space
         */
        public OccupancyDto(long spaceId, Instant parkedAt, Instant leftAt, boolean correctlyParked) {
            this.spaceId = spaceId;
            this.parkedAt = parkedAt;
            this.leftAt = leftAt;
            this.correctlyParked = correctlyParked;
        }

        public long spaceId() {
            return spaceId;
        }

        public Instant parkedAt() {
            return parkedAt;
        }

        public Instant leftAt() {
            return leftAt;
        }

        public boolean correctlyParked() {
            return correctlyParked;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof OccupancyDto that)) return false;
            return spaceId == that.spaceId && correctlyParked == that.correctlyParked
                    && Objects.equals(parkedAt, that.parkedAt) && Objects.equals(leftAt, that.leftAt);
        }

        @Override
        public int hashCode() {
            return Objects.hash(spaceId, parkedAt, leftAt, correctlyParked);
        }

        @Override
        public String toString() {
            return "OccupancyDto[spaceId=" + spaceId + ", parkedAt=" + parkedAt + ", leftAt=" + leftAt
                    + ", correctlyParked=" + correctlyParked + "]";
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof ParkingSessionDto that)) return false;
        return id == that.id && assignedSpaceId == that.assignedSpaceId && Objects.equals(request, that.request)
                && Objects.equals(userId, that.userId) && userType == that.userType && status == that.status
                && Objects.equals(enteredAt, that.enteredAt) && Objects.equals(arrivedAtExit, that.arrivedAtExit)
                && Objects.equals(exitGateCode, that.exitGateCode) && Objects.equals(exitedAt, that.exitedAt)
                && Objects.equals(paymentMethod, that.paymentMethod) && Objects.equals(occupancies, that.occupancies);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, request, userId, userType, assignedSpaceId, status,
                enteredAt, arrivedAtExit, exitGateCode, exitedAt, paymentMethod, occupancies);
    }

    @Override
    public String toString() {
        return "ParkingSessionDto[id=" + id + ", request=" + request + ", userId=" + userId
                + ", userType=" + userType + ", assignedSpaceId=" + assignedSpaceId + ", status=" + status
                + ", enteredAt=" + enteredAt + ", arrivedAtExit=" + arrivedAtExit + ", exitGateCode="
                + exitGateCode + ", exitedAt=" + exitedAt + ", paymentMethod=" + paymentMethod
                + ", occupancies=" + occupancies + "]";
    }
}
