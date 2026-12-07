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
import java.util.Objects;

/**
 * Wrong-parking incident information returned to a presentation layer.
 */
public class SecurityIncidentDto {
    private final long id;
    private final long sessionId;
    private final long assignedSpaceId;
    private final long lastWrongSpaceId;
    private final Status status;
    private final Instant detectedAt;
    private final Instant moveDeadline;
    private final AssignmentDto assignment;
    private final List<MessageDto> messages;
    private final FineDto fine;

    public enum Status {QUEUED, ASSIGNED, NOTIFIED, REVIEW_REQUIRED, RESOLVED, CLOSED_UNCORRECTED}

    public SecurityIncidentDto(long id, long sessionId, long assignedSpaceId, long lastWrongSpaceId,
                               Status status, Instant detectedAt, Instant moveDeadline,
                               AssignmentDto assignment, List<MessageDto> messages, FineDto fine) {
        this.id = id;
        this.sessionId = sessionId;
        this.assignedSpaceId = assignedSpaceId;
        this.lastWrongSpaceId = lastWrongSpaceId;
        this.status = status;
        this.detectedAt = detectedAt;
        this.moveDeadline = moveDeadline;
        this.assignment = assignment;
        this.messages = List.copyOf(messages);
        this.fine = fine;
    }

    public long id() {
        return id;
    }

    public long sessionId() {
        return sessionId;
    }

    public long assignedSpaceId() {
        return assignedSpaceId;
    }

    public long lastWrongSpaceId() {
        return lastWrongSpaceId;
    }

    public Status status() {
        return status;
    }

    public Instant detectedAt() {
        return detectedAt;
    }

    public Instant moveDeadline() {
        return moveDeadline;
    }

    public AssignmentDto assignment() {
        return assignment;
    }

    public List<MessageDto> messages() {
        return messages;
    }

    public FineDto fine() {
        return fine;
    }

    public static class AssignmentDto {
        private final long officerId;
        private final Instant assignedAt;
        private final Instant completedAt;

        public AssignmentDto(long officerId, Instant assignedAt, Instant completedAt) {
            this.officerId = officerId;
            this.assignedAt = assignedAt;
            this.completedAt = completedAt;
        }

        public long officerId() {
            return officerId;
        }

        public Instant assignedAt() {
            return assignedAt;
        }

        public Instant completedAt() {
            return completedAt;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof AssignmentDto that)) return false;
            return officerId == that.officerId && Objects.equals(assignedAt, that.assignedAt)
                    && Objects.equals(completedAt, that.completedAt);
        }

        @Override
        public int hashCode() {
            return Objects.hash(officerId, assignedAt, completedAt);
        }

        @Override
        public String toString() {
            return "AssignmentDto[officerId=" + officerId + ", assignedAt=" + assignedAt
                    + ", completedAt=" + completedAt + "]";
        }
    }

    public static class MessageDto {
        private final long officerId;
        private final PatrolMessageRequestDto.Type type;
        private final String text;
        private final Instant sentAt;

        public MessageDto(long officerId, PatrolMessageRequestDto.Type type, String text, Instant sentAt) {
            this.officerId = officerId;
            this.type = type;
            this.text = text;
            this.sentAt = sentAt;
        }

        public long officerId() {
            return officerId;
        }

        public PatrolMessageRequestDto.Type type() {
            return type;
        }

        public String text() {
            return text;
        }

        public Instant sentAt() {
            return sentAt;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof MessageDto that)) return false;
            return officerId == that.officerId && type == that.type && Objects.equals(text, that.text)
                    && Objects.equals(sentAt, that.sentAt);
        }

        @Override
        public int hashCode() {
            return Objects.hash(officerId, type, text, sentAt);
        }

        @Override
        public String toString() {
            return "MessageDto[officerId=" + officerId + ", type=" + type + ", text=" + text
                    + ", sentAt=" + sentAt + "]";
        }
    }

    public static class FineDto {
        private final Reason reason;
        private final BigDecimal amount;
        private final Instant issuedAt;

        public enum Reason {MOVE_DEADLINE_EXCEEDED, EXIT_WITHOUT_CORRECTION, CONFIRMED_BY_REVIEW}

        public FineDto(Reason reason, BigDecimal amount, Instant issuedAt) {
            this.reason = reason;
            this.amount = amount;
            this.issuedAt = issuedAt;
        }

        public Reason reason() {
            return reason;
        }

        public BigDecimal amount() {
            return amount;
        }

        public Instant issuedAt() {
            return issuedAt;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof FineDto that)) return false;
            return reason == that.reason && Objects.equals(amount, that.amount)
                    && Objects.equals(issuedAt, that.issuedAt);
        }

        @Override
        public int hashCode() {
            return Objects.hash(reason, amount, issuedAt);
        }

        @Override
        public String toString() {
            return "FineDto[reason=" + reason + ", amount=" + amount + ", issuedAt=" + issuedAt + "]";
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof SecurityIncidentDto that)) return false;
        return id == that.id && sessionId == that.sessionId && assignedSpaceId == that.assignedSpaceId
                && lastWrongSpaceId == that.lastWrongSpaceId && status == that.status
                && Objects.equals(detectedAt, that.detectedAt) && Objects.equals(moveDeadline, that.moveDeadline)
                && Objects.equals(assignment, that.assignment) && Objects.equals(messages, that.messages)
                && Objects.equals(fine, that.fine);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, sessionId, assignedSpaceId, lastWrongSpaceId, status, detectedAt,
                moveDeadline, assignment, messages, fine);
    }

    @Override
    public String toString() {
        return "SecurityIncidentDto[id=" + id + ", sessionId=" + sessionId + ", assignedSpaceId="
                + assignedSpaceId + ", lastWrongSpaceId=" + lastWrongSpaceId + ", status=" + status
                + ", detectedAt=" + detectedAt + ", moveDeadline=" + moveDeadline + ", assignment="
                + assignment + ", messages=" + messages + ", fine=" + fine + "]";
    }
}
