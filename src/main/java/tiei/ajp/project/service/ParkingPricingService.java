/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import tiei.ajp.project.model.ParkingCharge;
import tiei.ajp.project.model.ParkingPenalty;
import tiei.ajp.project.model.ParkingPricing;
import tiei.ajp.project.model.UserType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Calculates visit fees from the configured tariff, before recording any payment.
 */
public class ParkingPricingService {
    private final ParkingPricing pricing;

    public ParkingPricingService(ParkingPricing pricing) {
        this.pricing = Objects.requireNonNull(pricing, "Pricing policy is required");
    }

    /**
     * Calculates the standard fee for the supplied parking duration.
     *
     * @param duration time spent in parking spaces
     * @return the standard fee rounded according to the tariff
     */
    public BigDecimal standardFee(Duration duration) {
        if (duration.isNegative()) {
            throw new IllegalArgumentException("Parking duration cannot be negative");
        }
        long days = duration.toDays();
        Duration remainder = duration.minusDays(days);
        BigDecimal fee = wholeDayFee(days);
        if (remainder.isZero()) {
            return fee;
        }
        long hours = remainder.toHours();
        if (!remainder.minusHours(hours).isZero()) {
            hours++;
        }
        return fee.add(pricing.hourlyRate().multiply(BigDecimal.valueOf(hours))).min(wholeDayFee(days + 1));
    }

    /**
     * Applies the account's tariff and keeps fines as separate items.
     *
     * @param duration  actual parking duration
     * @param userType  category recorded on admission
     * @param penalties fines assessed for the visit
     * @return the itemized visit charge
     */
    public ParkingCharge calculate(Duration duration, UserType userType, List<ParkingPenalty> penalties) {
        BigDecimal baseFee = standardFee(duration);
        var policy = pricing.policy(userType);
        BigDecimal parkingFee;
        if (policy.settlement() == ParkingPricing.Settlement.MONTHLY_PASS) {
            Duration excess = duration.minus(pricing.includedStayPerVisit());
            parkingFee = standardFee(excess.isNegative() ? Duration.ZERO : excess);
        } else {
            BigDecimal payableRate = BigDecimal.valueOf(100 - policy.discountPercent(duration), 2);
            parkingFee = baseFee.multiply(payableRate).setScale(2, RoundingMode.HALF_UP);
        }
        return new ParkingCharge(pricing.currency(), duration, baseFee, parkingFee, policy.settlement(), penalties);
    }

    private BigDecimal wholeDayFee(long days) {
        int remainder = (int) (days % 7);
        BigDecimal amount = pricing.weeklyRate().multiply(BigDecimal.valueOf(days / 7))
                .add(pricing.dailyRate(3).multiply(BigDecimal.valueOf(remainder / 3)));
        return remainder % 3 == 0 ? amount : amount.add(pricing.dailyRate(remainder % 3));
    }
}
