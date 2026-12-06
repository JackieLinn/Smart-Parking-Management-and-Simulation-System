/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A wrong-parking incident can result in at most one fine.
 */
public class Fine {
    public enum Reason {MOVE_DEADLINE_EXCEEDED, EXIT_WITHOUT_CORRECTION, CONFIRMED_BY_REVIEW}

    private final long incidentId;
    private final Reason reason;
    private final BigDecimal amount;
    private final Instant issuedAt;

    public Fine(long incidentId, Reason reason, BigDecimal amount, Instant issuedAt) {
        this.incidentId = incidentId;
        this.reason = reason;
        this.amount = amount;
        this.issuedAt = issuedAt;
    }

    /**
     * Identifies the incident that resulted in the fine.
     *
     * @return the incident ID
     */
    public long incidentId() {
        return incidentId;
    }

    /**
     * Explains why the fine was issued.
     *
     * @return the recorded fine reason
     */
    public Reason reason() {
        return reason;
    }

    /**
     * Provides the amount due for this fine.
     *
     * @return the fine amount
     */
    public BigDecimal amount() {
        return amount;
    }

    /**
     * Provides the time the fine was issued.
     *
     * @return the issuance time
     */
    public Instant issuedAt() {
        return issuedAt;
    }
}
