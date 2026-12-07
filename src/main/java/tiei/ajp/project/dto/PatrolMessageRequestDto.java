/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.time.Instant;
import java.util.Objects;

/**
 * Patrol update submitted through the application boundary.
 */
public class PatrolMessageRequestDto {
    private final long officerId;
    private final Type type;
    private final String text;
    private final Instant sentAt;

    public PatrolMessageRequestDto(long officerId, Type type, String text, Instant sentAt) {
        this.officerId = officerId;
        this.type = type;
        this.text = text;
        this.sentAt = sentAt;
    }

    public long officerId() {
        return officerId;
    }

    public Type type() {
        return type;
    }

    public String text() {
        return text;
    }

    public Instant sentAt() {
        return sentAt;
    }

    public enum Type {ARRIVED, DRIVER_NOTIFIED}

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof PatrolMessageRequestDto that)) return false;
        return officerId == that.officerId && type == that.type && Objects.equals(text, that.text)
                && Objects.equals(sentAt, that.sentAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(officerId, type, text, sentAt);
    }

    @Override
    public String toString() {
        return "PatrolMessageRequestDto[officerId=" + officerId + ", type=" + type + ", text=" + text
                + ", sentAt=" + sentAt + "]";
    }
}
