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

/**
 * The simulated purchase of a vehicle's monthly transport pass.
 */
public class TransportPassPaymentDto {
    private final long userId;
    private final String plate;
    private final YearMonth month;
    private final BigDecimal amount;
    private final Instant paidAt;

    public TransportPassPaymentDto(long userId, String plate, YearMonth month, BigDecimal amount, Instant paidAt) {
        this.userId = userId;
        this.plate = plate;
        this.month = month;
        this.amount = amount;
        this.paidAt = paidAt;
    }

    public long userId() {
        return userId;
    }

    public String plate() {
        return plate;
    }

    public YearMonth month() {
        return month;
    }

    public BigDecimal amount() {
        return amount;
    }

    public Instant paidAt() {
        return paidAt;
    }
}
