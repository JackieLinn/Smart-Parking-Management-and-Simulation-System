/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Records a vehicle's arrival at a gate and whether a parking space has been assigned.
 */
public class EntryQueueRequest {
    private final long id;
    private final ParkingRequest request;
    private final ParkingUser user;
    private final String gateCode;
    private final Instant requestedAt;
    private final Status status;
    private final Long sessionId;
    private final Instant assignedAt;

    public enum Status {WAITING, ASSIGNED}

    public EntryQueueRequest(long id, ParkingRequest request, ParkingUser user, String gateCode,
                             Instant requestedAt, Status status, Long sessionId, Instant assignedAt) {
        this.request = Objects.requireNonNull(request, "Parking request is required");
        this.gateCode = Objects.requireNonNull(gateCode, "Gate code is required");
        this.requestedAt = Objects.requireNonNull(requestedAt, "Request time is required");
        this.status = Objects.requireNonNull(status, "Queue status is required");
        if (id <= 0 || this.gateCode.isBlank()) {
            throw new IllegalArgumentException("Invalid entry queue request");
        }
        if (status == Status.WAITING && (sessionId != null || assignedAt != null)) {
            throw new IllegalArgumentException("A waiting request cannot have an assigned session");
        }
        if (status == Status.ASSIGNED && (sessionId == null || assignedAt == null
                || assignedAt.isBefore(requestedAt))) {
            throw new IllegalArgumentException("An assigned request requires a valid assignment time and session");
        }
        this.id = id;
        this.user = user;
        this.sessionId = sessionId;
        this.assignedAt = assignedAt;
    }

    public long id() {
        return id;
    }

    public ParkingRequest request() {
        return request;
    }

    public ParkingUser user() {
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

    /**
     * Reports whether the vehicle is still waiting for an eligible parking space.
     *
     * @return whether the request has not been assigned
     */
    public boolean waiting() {
        return status == Status.WAITING;
    }

    /**
     * Returns this request with the parking session assigned by the admission service.
     *
     * @param assignedSessionId the created parking session ID
     * @param at                the assignment time
     * @return the assigned request snapshot
     */
    public EntryQueueRequest assign(long assignedSessionId, Instant at) {
        if (!waiting()) {
            throw new IllegalStateException("Entry request is already assigned");
        }
        return new EntryQueueRequest(id, request, user, gateCode, requestedAt, Status.ASSIGNED,
                assignedSessionId, at);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof EntryQueueRequest that)) return false;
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
        return "EntryQueueRequest[id=" + id + ", request=" + request + ", user=" + user + ", gateCode="
                + gateCode + ", requestedAt=" + requestedAt + ", status=" + status + ", sessionId="
                + sessionId + ", assignedAt=" + assignedAt + "]";
    }
}
