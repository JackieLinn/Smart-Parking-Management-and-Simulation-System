/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.time.Instant;
import java.util.List;

/**
 * Parking-session data returned to a presentation layer without exposing the mutable domain entity.
 */
public record ParkingSessionDto(long id, ParkingRequestDto request, Long userId,
                                ParkingUserDto.AccountCategory userType,
                                long assignedSpaceId, Status status, Instant enteredAt,
                                Instant arrivedAtExit, Instant exitedAt, List<OccupancyDto> occupancies) {
    public enum Status {RESERVED, ENTERED, PARKED, LEFT_SPACE, AT_EXIT, PAID, EXITED}

    public ParkingSessionDto {
        occupancies = List.copyOf(occupancies);
    }

    /**
     * Actual parking period reported for one space.
     *
     * @param spaceId         the observed space ID
     * @param parkedAt        the time parking began
     * @param leftAt          the time the vehicle left, or {@code null} while it remains parked
     * @param correctlyParked whether this was the assigned space
     */
    public record OccupancyDto(long spaceId, Instant parkedAt, Instant leftAt, boolean correctlyParked) {
    }
}
