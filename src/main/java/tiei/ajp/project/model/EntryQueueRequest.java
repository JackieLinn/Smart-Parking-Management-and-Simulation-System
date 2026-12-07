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
public record EntryQueueRequest(long id, ParkingRequest request, ParkingUser user, String gateCode,
                                Instant requestedAt, Status status, Long sessionId, Instant assignedAt) {
    public enum Status {WAITING, ASSIGNED}

    public EntryQueueRequest {
        request = Objects.requireNonNull(request, "Parking request is required");
        gateCode = Objects.requireNonNull(gateCode, "Gate code is required");
        requestedAt = Objects.requireNonNull(requestedAt, "Request time is required");
        status = Objects.requireNonNull(status, "Queue status is required");
        if (id <= 0 || gateCode.isBlank()) {
            throw new IllegalArgumentException("Invalid entry queue request");
        }
        if (status == Status.WAITING && (sessionId != null || assignedAt != null)) {
            throw new IllegalArgumentException("A waiting request cannot have an assigned session");
        }
        if (status == Status.ASSIGNED && (sessionId == null || assignedAt == null
                || assignedAt.isBefore(requestedAt))) {
            throw new IllegalArgumentException("An assigned request requires a valid assignment time and session");
        }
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
}
