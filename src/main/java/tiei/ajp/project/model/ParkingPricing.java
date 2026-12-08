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
import java.util.Map;

/**
 * Configured base tariffs, user policies and fine amounts.
 */
public class ParkingPricing {
    public enum Settlement {
        ELECTRONIC_PAYMENT_AT_EXIT, AUTOMATIC_DEBIT_PER_VISIT, MONTHLY_AUTOMATIC_DEBIT, MONTHLY_PASS
    }

    private final Currency currency;
    private final BigDecimal hourlyRate;
    private final List<BigDecimal> dailyRates;
    private final BigDecimal weeklyRate;
    private final Map<UserType, UserPolicy> userPolicies;
    private final BigDecimal monthlyPassPricePerVehicle;
    private final Duration includedStayPerVisit;
    private final Map<ParkingPenalty.Type, BigDecimal> fineAmounts;

    public ParkingPricing(Currency currency, BigDecimal hourlyRate, List<BigDecimal> dailyRates,
                          BigDecimal weeklyRate, Map<UserType, UserPolicy> userPolicies,
                          BigDecimal monthlyPassPricePerVehicle, Duration includedStayPerVisit,
                          Map<ParkingPenalty.Type, BigDecimal> fineAmounts) {
        this.currency = currency;
        this.hourlyRate = hourlyRate;
        this.dailyRates = List.copyOf(dailyRates);
        this.weeklyRate = weeklyRate;
        this.userPolicies = Map.copyOf(userPolicies);
        this.monthlyPassPricePerVehicle = monthlyPassPricePerVehicle;
        this.includedStayPerVisit = includedStayPerVisit;
        this.fineAmounts = Map.copyOf(fineAmounts);
    }

    public Currency currency() {
        return currency;
    }

    public BigDecimal hourlyRate() {
        return hourlyRate;
    }

    public BigDecimal dailyRate(int days) {
        return dailyRates.get(days - 1);
    }

    public BigDecimal weeklyRate() {
        return weeklyRate;
    }

    public UserPolicy policy(UserType type) {
        return userPolicies.get(type);
    }

    public BigDecimal monthlyPassPricePerVehicle() {
        return monthlyPassPricePerVehicle;
    }

    public Duration includedStayPerVisit() {
        return includedStayPerVisit;
    }

    public BigDecimal fineAmount(ParkingPenalty.Type type) {
        return fineAmounts.get(type);
    }

    public static class UserPolicy {
        private final Settlement settlement;
        private final int discountPercent;
        private final Duration discountAppliesBelow;

        public UserPolicy(Settlement settlement, int discountPercent, Duration discountAppliesBelow) {
            this.settlement = settlement;
            this.discountPercent = discountPercent;
            this.discountAppliesBelow = discountAppliesBelow;
        }

        public Settlement settlement() {
            return settlement;
        }

        /**
         * Gets the discount for this visit, using an exclusive duration limit when configured.
         *
         * @param duration the actual parking duration
         * @return the applicable discount percentage
         */
        public int discountPercent(Duration duration) {
            return discountAppliesBelow == null || duration.compareTo(discountAppliesBelow) < 0
                    ? discountPercent : 0;
        }
    }
}
