/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Wrong-parking incident information returned to a presentation layer.
 */
public record SecurityIncidentDto(long id, long sessionId, long assignedSpaceId, long lastWrongSpaceId,
                                  Status status, Instant detectedAt, Instant moveDeadline,
                                  AssignmentDto assignment, List<MessageDto> messages, FineDto fine) {
    public enum Status {QUEUED, ASSIGNED, NOTIFIED, REVIEW_REQUIRED, RESOLVED, CLOSED_UNCORRECTED}

    public SecurityIncidentDto {
        messages = List.copyOf(messages);
    }

    public record AssignmentDto(long officerId, Instant assignedAt, Instant completedAt) {
    }

    public record MessageDto(long officerId, PatrolMessageRequestDto.Type type, String text, Instant sentAt) {
    }

    public record FineDto(Reason reason, BigDecimal amount, Instant issuedAt) {
        public enum Reason {MOVE_DEADLINE_EXCEEDED, EXIT_WITHOUT_CORRECTION, CONFIRMED_BY_REVIEW}
    }
}
