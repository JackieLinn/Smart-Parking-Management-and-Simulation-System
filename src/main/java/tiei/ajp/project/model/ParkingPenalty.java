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
 * A fine assessed for a parking visit.
 */
public class ParkingPenalty {
    public enum Type {WRONG_PARKING, UNAUTHORIZED_ACCESSIBLE_SPACE_USE, DECLARED_STAY_OVERRUN}

    private final Type type;
    private final BigDecimal amount;
    private final Instant issuedAt;
    private final Long spaceId;
    private final Long officerId;

    public ParkingPenalty(Type type, BigDecimal amount, Instant issuedAt, Long spaceId, Long officerId) {
        this.type = type;
        this.amount = amount;
        this.issuedAt = issuedAt;
        this.spaceId = spaceId;
        this.officerId = officerId;
    }

    public Type type() {
        return type;
    }

    public BigDecimal amount() {
        return amount;
    }

    public Instant issuedAt() {
        return issuedAt;
    }

    public Long spaceId() {
        return spaceId;
    }

    public Long officerId() {
        return officerId;
    }
}
