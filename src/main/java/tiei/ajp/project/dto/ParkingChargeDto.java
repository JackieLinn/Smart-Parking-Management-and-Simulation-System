/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.dto;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

/**
 * The exit quote or the final amounts settled for a visit.
 */
public class ParkingChargeDto {
    private final String currency;
    private final Duration duration;
    private final BigDecimal baseParkingFee;
    private final BigDecimal parkingFee;
    private final BigDecimal electronicPaymentAtExit;
    private final BigDecimal automaticDebitAtExit;
    private final BigDecimal monthlyParkingFee;
    private final List<ParkingPenaltyDto> penalties;

    public ParkingChargeDto(String currency, Duration duration, BigDecimal baseParkingFee, BigDecimal parkingFee,
                            BigDecimal electronicPaymentAtExit, BigDecimal automaticDebitAtExit,
                            BigDecimal monthlyParkingFee, List<ParkingPenaltyDto> penalties) {
        this.currency = currency;
        this.duration = duration;
        this.baseParkingFee = baseParkingFee;
        this.parkingFee = parkingFee;
        this.electronicPaymentAtExit = electronicPaymentAtExit;
        this.automaticDebitAtExit = automaticDebitAtExit;
        this.monthlyParkingFee = monthlyParkingFee;
        this.penalties = List.copyOf(penalties);
    }

    public String currency() {
        return currency;
    }

    public Duration duration() {
        return duration;
    }

    public BigDecimal baseParkingFee() {
        return baseParkingFee;
    }

    public BigDecimal parkingFee() {
        return parkingFee;
    }

    public BigDecimal electronicPaymentAtExit() {
        return electronicPaymentAtExit;
    }

    public BigDecimal automaticDebitAtExit() {
        return automaticDebitAtExit;
    }

    public BigDecimal monthlyParkingFee() {
        return monthlyParkingFee;
    }

    public List<ParkingPenaltyDto> penalties() {
        return penalties;
    }
}
