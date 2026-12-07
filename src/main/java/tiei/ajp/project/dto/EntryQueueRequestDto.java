/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.time.Instant;

/**
 * Entry-queue state returned to a presentation layer.
 */
public record EntryQueueRequestDto(long id, ParkingRequestDto request, ParkingUserDto user, String gateCode,
                                   Instant requestedAt, Status status, Long sessionId, Instant assignedAt) {
    public enum Status {WAITING, ASSIGNED}
}
