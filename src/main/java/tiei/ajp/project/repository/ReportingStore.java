/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.UserType;

/**
 * Provides persisted runs and records for reporting.
 */
public interface ReportingStore {
    /**
     * Returns the currently open run ID, or zero when no run is open.
     *
     * @return the active run ID, or zero if no run is open
     */
    long runId();

    /**
     * Lists reportable runs for the configured airport with the newest first.
     *
     * @return the reportable runs ordered newest first
     */
    List<ReportRun> reportRuns();

    /**
     * Reads the parking sessions for the selected run.
     *
     * @param runId the simulation run identifier
     * @return the parking sessions associated with the selected run
     */
    List<ParkingSession> history(long runId);

    /**
     * Reads approved payments for the requested interval and outstanding monthly balances for the run.
     *
     * @param run the simulation run to report on
     * @param from the inclusive start of the report interval
     * @param until the exclusive end of the report interval
     * @param type the payment type filter, or {@code null} for all types
     * @return the filtered payments and the run's outstanding monthly balances
     */
    FinanceData financeData(long run, Instant from, Instant until, String type);

    /**
     * Lists plates with at least two recorded entries in the run.
     *
     * @param run the selected simulation run ID
     * @return qualifying plates in plate order
     */
    List<String> repeatVisitPlates(long run);

    /**
     * Reads visits and monthly financial records associated with a plate in the selected run.
     *
     * @param run the run to search for this plate
     * @param plate the vehicle registration plate
     * @return the visits, monthly bills and transport passes for the plate
     */
    VehicleHistory vehicleHistory(long run, String plate);

    /**
     * Groups a plate's parking visits with the related employee bills and transport passes.
     *
     * @param visits the recorded visits for the selected plate
     * @param monthlyPayments the employee bills and transport passes associated with the plate
     */
    public record VehicleHistory(List<Visit> visits, List<MonthlyPayment> monthlyPayments) {
        /**
         * Summarizes a visit's account, entry and exit times, and any associated charge and bill.
         *
         * @param id the parking session ID
         * @param userId the stored account ID, or {@code null} for an anonymous visit
         * @param userType the driver's recorded user category
         * @param enteredAt the entrance crossing time, or {@code null} before entry
         * @param exitedAt the exit crossing time, or {@code null} before exit
         * @param parkingFee the parking fee after discounts, if calculated
         * @param currency the charge currency, or {@code null} before a charge is recorded
         * @param billId the linked employee monthly bill ID, if applicable
         */
        public record Visit(long id, Long userId, UserType userType, Instant enteredAt, Instant exitedAt,
                            BigDecimal parkingFee, String currency, Long billId) {}

        /**
         * Summarizes an employee monthly bill or transport pass and its recorded payment time.
         *
         * @param id the ID of the bill or pass record
         * @param type the type of monthly transaction
         * @param month the calendar billing month
         * @param amount the monetary amount in the stated currency
         * @param currency the ISO currency code used for the amount
         * @param paidAt the completed payment time, or {@code null} if unpaid
         */
        public record MonthlyPayment(long id, String type, YearMonth month, BigDecimal amount,
                                     String currency, Instant paidAt) {}
    }

    /**
     * Represents one approved transaction shown in the finance ledger.
     *
     * @param id the payment transaction ID
     * @param type the business purpose of the payment
     * @param method the recorded payment method
     * @param amount the monetary amount in the stated currency
     * @param currency the ISO currency code used for the amount
     * @param at the instant the payment completed
     * @param plate the plate when the transaction is associated with one
     */
    public record ReportPayment(long id, String type, String method, BigDecimal amount,
                                String currency, Instant at, String plate) {
    }

    /**
     * Pairs a monetary total with its ISO currency code.
     *
     * @param currency the ISO currency code used for the amount
     * @param amount the monetary amount in the stated currency
     */
    public record CurrencyTotal(String currency, BigDecimal amount) {
    }

    /**
     * Carries filtered payments and outstanding balances for report aggregation.
     *
     * @param payments the approved payment records
     * @param outstanding the outstanding monthly balances grouped by currency
     */
    public record FinanceData(List<ReportPayment> payments, List<CurrencyTotal> outstanding) {
    }

    /**
     * Identifies a reportable simulation and its simulated time range.
     */
    public static class ReportRun {
        private final long id;
        private final String name;
        private final Instant at;
        private final Instant start;

        public ReportRun(long id, String name, Instant at, Instant start) {
            this.id = id;
            this.name = name;
            this.at = at;
            this.start = start;
        }

        public long id() {
            return id;
        }

        public String name() {
            return name;
        }

        public Instant at() {
            return at;
        }

        public Instant start() {
            return start;
        }

        @Override
        public String toString() {
            return "#" + id + " · " + name;
        }
    }
}
