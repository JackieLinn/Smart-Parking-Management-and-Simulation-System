/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Currency;
import java.util.List;

/**
 * Itemized amounts for one parking visit.
 */
public class ParkingCharge {
    private final Currency currency;
    private final Duration duration;
    private final BigDecimal baseParkingFee;
    private final BigDecimal parkingFee;
    private final ParkingPricing.Settlement settlement;
    private final List<ParkingPenalty> penalties;

    public ParkingCharge(Currency currency, Duration duration, BigDecimal baseParkingFee, BigDecimal parkingFee,
                         ParkingPricing.Settlement settlement, List<ParkingPenalty> penalties) {
        this.currency = currency;
        this.duration = duration;
        this.baseParkingFee = baseParkingFee;
        this.parkingFee = parkingFee;
        this.settlement = settlement;
        this.penalties = List.copyOf(penalties);
    }

    public Currency currency() {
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

    public ParkingPricing.Settlement settlement() {
        return settlement;
    }

    public List<ParkingPenalty> penalties() {
        return penalties;
    }

    public BigDecimal penaltyTotal() {
        return penalties.stream().map(ParkingPenalty::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal electronicPaymentAtExit() {
        return switch (settlement) {
            case ELECTRONIC_PAYMENT_AT_EXIT, MONTHLY_PASS -> parkingFee.add(penaltyTotal());
            case AUTOMATIC_DEBIT_PER_VISIT, MONTHLY_AUTOMATIC_DEBIT -> penaltyTotal();
        };
    }

    public BigDecimal automaticDebitAtExit() {
        return settlement == ParkingPricing.Settlement.AUTOMATIC_DEBIT_PER_VISIT ? parkingFee : BigDecimal.ZERO;
    }

    public BigDecimal monthlyParkingFee() {
        return settlement == ParkingPricing.Settlement.MONTHLY_AUTOMATIC_DEBIT ? parkingFee : BigDecimal.ZERO;
    }
}
