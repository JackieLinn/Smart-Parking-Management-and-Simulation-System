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
 * Entry-queue state returned to a presentation layer.
 */
public class EntryQueueRequestDto {
    private final long id;
    private final ParkingRequestDto request;
    private final ParkingUserDto user;
    private final String gateCode;
    private final Instant requestedAt;
    private final Status status;
    private final Long sessionId;
    private final Instant assignedAt;

    public EntryQueueRequestDto(long id, ParkingRequestDto request, ParkingUserDto user, String gateCode,
                                Instant requestedAt, Status status, Long sessionId, Instant assignedAt) {
        this.id = id;
        this.request = request;
        this.user = user;
        this.gateCode = gateCode;
        this.requestedAt = requestedAt;
        this.status = status;
        this.sessionId = sessionId;
        this.assignedAt = assignedAt;
    }

    public long id() {
        return id;
    }

    public ParkingRequestDto request() {
        return request;
    }

    public ParkingUserDto user() {
        return user;
    }

    public String gateCode() {
        return gateCode;
    }

    public Instant requestedAt() {
        return requestedAt;
    }

    public Status status() {
        return status;
    }

    public Long sessionId() {
        return sessionId;
    }

    public Instant assignedAt() {
        return assignedAt;
    }

    public enum Status {WAITING, ASSIGNED}

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof EntryQueueRequestDto that)) return false;
        return id == that.id && Objects.equals(request, that.request) && Objects.equals(user, that.user)
                && Objects.equals(gateCode, that.gateCode) && Objects.equals(requestedAt, that.requestedAt)
                && status == that.status && Objects.equals(sessionId, that.sessionId)
                && Objects.equals(assignedAt, that.assignedAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, request, user, gateCode, requestedAt, status, sessionId, assignedAt);
    }

    @Override
    public String toString() {
        return "EntryQueueRequestDto[id=" + id + ", request=" + request + ", user=" + user
                + ", gateCode=" + gateCode + ", requestedAt=" + requestedAt + ", status=" + status
                + ", sessionId=" + sessionId + ", assignedAt=" + assignedAt + "]";
    }
}
