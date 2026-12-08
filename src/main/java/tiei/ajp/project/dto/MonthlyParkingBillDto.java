/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

/**
 * An employee's monthly bill and simulated debit status.
 */
public class MonthlyParkingBillDto {
    private final long userId;
    private final YearMonth month;
    private final List<Long> sessionIds;
    private final BigDecimal total;
    private final Instant debitedAt;

    public MonthlyParkingBillDto(long userId, YearMonth month, List<Long> sessionIds,
                                 BigDecimal total, Instant debitedAt) {
        this.userId = userId;
        this.month = month;
        this.sessionIds = List.copyOf(sessionIds);
        this.total = total;
        this.debitedAt = debitedAt;
    }

    public long userId() {
        return userId;
    }

    public YearMonth month() {
        return month;
    }

    public List<Long> sessionIds() {
        return sessionIds;
    }

    public BigDecimal total() {
        return total;
    }

    public Instant debitedAt() {
        return debitedAt;
    }
}
