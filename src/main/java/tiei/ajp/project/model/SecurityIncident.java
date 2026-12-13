/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Tracks one unresolved wrong-parking incident across spaces with the same patrol assignment and deadline.
 */
public class SecurityIncident {
    public enum Status {QUEUED, ASSIGNED, NOTIFIED, REVIEW_REQUIRED, RESOLVED, CLOSED_UNCORRECTED}

    private final long id;
    private final long sessionId;
    private final long assignedSpaceId;
    private final Instant detectedAt;
    private final List<PatrolMessage> messages = new ArrayList<>();
    private long lastWrongSpaceId;
    private PatrolAssignment assignment;
    private Instant moveDeadline;
    private Instant closedAt;
    private boolean corrected;
    private boolean reviewRequired;
    private boolean reviewed;
    private Fine fine;

    public SecurityIncident(long id, long sessionId, long assignedSpaceId, long wrongSpaceId, Instant detectedAt) {
        this.id = id;
        this.sessionId = sessionId;
        this.assignedSpaceId = assignedSpaceId;
        this.lastWrongSpaceId = wrongSpaceId;
        this.detectedAt = Objects.requireNonNull(detectedAt);
    }

    /**
     * Dispatches an available patrol officer to the queued incident.
     *
     * @param officerId the ID of the available patrol officer
     * @param at        the timestamp of the event or operation
     */
    public void assign(long officerId, Instant at) {
        if (status() != Status.QUEUED || at.isBefore(detectedAt)) {
            throw new IllegalStateException("Incident is not ready for dispatch");
        }
        assignment = new PatrolAssignment(officerId, at);
    }

    /**
     * Records the officer's report and starts the move deadline after the driver is notified.
     *
     * @param message     the patrol report
     * @param gracePeriod the time allowed to move after driver notification
     */
    public void report(PatrolMessage message, Duration gracePeriod) {
        if (!isOpen() || assignment == null || assignment.officerId() != message.officerId()) {
            throw new IllegalStateException("Officer does not have an active assignment for this incident");
        }
        // Accept each report type once so a repeated notification preserves the original deadline.
        if (messages.stream().anyMatch(previous -> previous.type() == message.type())) {
            return;
        }
        if (assignment.completedAt() != null) {
            throw new IllegalStateException("Patrol assignment is already complete");
        }
        Instant previous = messages.isEmpty() ? assignment.assignedAt() : messages.getLast().sentAt();
        if (message.sentAt().isBefore(previous)) {
            throw new IllegalArgumentException("Patrol report precedes the previous action");
        }
        if (message.type() == PatrolMessage.Type.DRIVER_NOTIFIED) {
            moveDeadline = message.sentAt().plus(gracePeriod);
            assignment.complete(message.sentAt());
        }
        messages.add(message);
    }

    /**
     * Updates the observed space while keeping the open incident.
     *
     * @param spaceId the parking space ID
     */
    public void observeAnotherWrongSpace(long spaceId) {
        lastWrongSpaceId = spaceId;
    }

    /**
     * Checks that the driver was notified and no manual review takes precedence.
     *
     * @return whether the incident can be fined automatically
     */
    public boolean allowsAutomaticFine() {
        return isOpen() && moveDeadline != null && !reviewRequired && !reviewed;
    }

    /**
     * Records a fine if the incident does not already have one.
     *
     * @param reason the reason for issuing the fine
     * @param amount the fine amount
     * @param at     the timestamp of the event or operation
     */
    public void issueFine(Fine.Reason reason, BigDecimal amount, Instant at) {
        if (fine == null) {
            fine = new Fine(id, reason, amount, at);
        }
    }

    /**
     * Marks an open incident for manual review.
     */
    public void requestReview() {
        if (!isOpen()) {
            throw new IllegalStateException("Incident has already closed");
        }
        reviewRequired = true;
    }

    /**
     * Applies the review decision by confirming or removing the fine.
     *
     * @param upholdFine whether the review confirms that a fine is due
     * @param amount     the fine amount
     * @param at         the timestamp of the event or operation
     */
    public void completeReview(boolean upholdFine, BigDecimal amount, Instant at) {
        if (!reviewRequired) {
            throw new IllegalStateException("Incident is not awaiting review");
        }
        if (upholdFine) {
            issueFine(Fine.Reason.CONFIRMED_BY_REVIEW, amount, at);
        } else {
            fine = null;
        }
        reviewRequired = false;
        reviewed = true;
    }

    /**
     * Records the incident outcome and completes any outstanding patrol assignment.
     *
     * @param corrected whether the vehicle returned to its assigned space
     * @param at        the timestamp of the event or operation
     */
    public void close(boolean corrected, Instant at) {
        this.corrected = corrected;
        closedAt = at;
        if (assignment != null) {
            assignment.complete(at);
        }
    }

    /**
     * Derives the current status from dispatch, notification, review, and closure.
     *
     * @return the current incident status
     */
    public Status status() {
        if (reviewRequired) {
            return Status.REVIEW_REQUIRED;
        }
        if (!isOpen()) {
            return corrected ? Status.RESOLVED : Status.CLOSED_UNCORRECTED;
        }
        if (moveDeadline != null) {
            return Status.NOTIFIED;
        }
        return assignment == null ? Status.QUEUED : Status.ASSIGNED;
    }

    /**
     * Checks whether a closing time has been recorded.
     *
     * @return whether the incident is still open
     */
    public boolean isOpen() {
        return closedAt == null;
    }

    /**
     * A review can still need attention after the vehicle leaves.
     *
     * @return {@code true} while the incident is open or still needs review
     */
    public boolean requiresAttention() {
        return isOpen() || reviewRequired;
    }

    /**
     * Identifies the incident.
     *
     * @return the incident ID
     */
    public long id() {
        return id;
    }

    /**
     * Identifies the parking visit involved in the incident.
     *
     * @return the parking session ID
     */
    public long sessionId() {
        return sessionId;
    }

    /**
     * Identifies the space the vehicle should have used.
     *
     * @return the assigned space ID
     */
    public long assignedSpaceId() {
        return assignedSpaceId;
    }

    /**
     * Identifies the most recent wrong space observed for the incident.
     *
     * @return the observed wrong space ID
     */
    public long lastWrongSpaceId() {
        return lastWrongSpaceId;
    }

    /**
     * Provides the time of the first wrong-space observation.
     *
     * @return the incident detection time
     */
    public Instant detectedAt() {
        return detectedAt;
    }

    /**
     * Provides the dispatch information for this incident.
     *
     * @return the patrol assignment, or {@code null} before dispatch
     */
    public PatrolAssignment assignment() {
        return assignment;
    }

    /**
     * Lists reports in the order they were accepted.
     *
     * @return a snapshot of the patrol reports
     */
    public List<PatrolMessage> messages() {
        return List.copyOf(messages);
    }

    /**
     * Provides the deadline established when the driver was told to move.
     *
     * @return the deadline, or {@code null} before driver notification
     */
    public Instant moveDeadline() {
        return moveDeadline;
    }

    /**
     * Provides the time the incident was closed.
     *
     * @return the closure time, or {@code null} while open
     */
    public Instant closedAt() {
        return closedAt;
    }

    /**
     * Provides the fine currently associated with the incident.
     *
     * @return the recorded fine, or {@code null} if there is none
     */
    public Fine fine() {
        return fine;
    }

    public boolean corrected() {
        return corrected;
    }

    public boolean reviewed() {
        return reviewed;
    }

    /**
     * Copies the incident state for reporting to the console.
     *
     * @return a copy of the incident with its current assignment, messages and fine
     */
    public SecurityIncident snapshot() {
        var copy = new SecurityIncident(id, sessionId, assignedSpaceId, lastWrongSpaceId, detectedAt);
        copy.restoreState(assignment == null ? null : assignment.officerId(),
                assignment == null ? null : assignment.assignedAt(), assignment == null ? null : assignment.completedAt(),
                moveDeadline, closedAt, corrected, reviewRequired, reviewed, messages(), fine);
        return copy;
    }

    /**
     * Rebuilds the incident's assignment, review state, patrol messages and fine from persisted values.
     *
     * @param officer the assigned officer ID, or {@code null} before assignment
     * @param assigned the time the officer was assigned
     * @param completed the time the patrol assignment was completed
     * @param deadline the deadline for moving the vehicle
     * @param closed the time the incident was closed
     * @param corrected whether the vehicle moved to the correct space
     * @param reviewRequired whether the occupancy needs a manual review
     * @param reviewed whether the review was completed
     * @param reports the saved patrol messages
     * @param fine the fine assessed for the incident, if any
     */
    public void restoreState(Long officer, Instant assigned, Instant completed, Instant deadline, Instant closed,
                             boolean corrected, boolean reviewRequired, boolean reviewed,
                             List<PatrolMessage> reports, Fine fine) {
        if (officer != null) {
            assignment = new PatrolAssignment(officer, assigned);
            if (completed != null) assignment.complete(completed);
        }
        moveDeadline = deadline;
        closedAt = closed;
        this.corrected = corrected;
        this.reviewRequired = reviewRequired;
        this.reviewed = reviewed;
        messages.addAll(reports);
        this.fine = fine;
    }
}
