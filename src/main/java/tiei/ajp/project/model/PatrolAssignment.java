/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.time.Instant;

/**
 * Records the assigned officer, dispatch time, and when the officer becomes available again.
 */
public class PatrolAssignment {
    private final long officerId;
    private final Instant assignedAt;
    private Instant completedAt;

    PatrolAssignment(long officerId, Instant assignedAt) {
        this.officerId = officerId;
        this.assignedAt = assignedAt;
    }

    /**
     * Records when the officer finished this assignment if it is still active.
     *
     * @param at the timestamp of the event or operation
     */
    void complete(Instant at) {
        if (completedAt == null) {
            completedAt = at;
        }
    }

    /**
     * Identifies the dispatched officer.
     *
     * @return the assigned officer ID
     */
    public long officerId() {
        return officerId;
    }

    /**
     * Provides the dispatch time.
     *
     * @return the time the assignment was made
     */
    public Instant assignedAt() {
        return assignedAt;
    }

    /**
     * Provides the time the officer became available again.
     *
     * @return the completion time, or {@code null} while assigned
     */
    public Instant completedAt() {
        return completedAt;
    }
}
