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
    long runId();

    List<ReportRun> reportRuns();

    List<ParkingSession> history(long runId);

    FinanceData financeData(long run, Instant from, Instant until, String type);

    List<String> repeatVisitPlates(long run);

    VehicleHistory vehicleHistory(long run, String plate);

    public record VehicleHistory(List<Visit> visits, List<MonthlyPayment> monthlyPayments) {
        public record Visit(long id, Long userId, UserType userType, Instant enteredAt, Instant exitedAt,
                            BigDecimal parkingFee, String currency, Long billId) {}

        public record MonthlyPayment(long id, String type, YearMonth month, BigDecimal amount,
                                     String currency, Instant paidAt) {}
    }

    public record ReportPayment(long id, String type, String method, BigDecimal amount,
                                String currency, Instant at, String plate) {
    }

    public record CurrencyTotal(String currency, BigDecimal amount) {
    }

    public record FinanceData(List<ReportPayment> payments, List<CurrencyTotal> outstanding) {
    }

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
