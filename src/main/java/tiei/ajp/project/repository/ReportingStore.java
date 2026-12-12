/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import tiei.ajp.project.model.ParkingSession;

/**
 * Provides persisted runs and records for reporting.
 */
public interface ReportingStore {
    long runId();

    List<ReportRun> reportRuns();

    List<ParkingSession> history(long runId);

    FinanceData financeData(long run, Instant from, Instant until, String type);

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
