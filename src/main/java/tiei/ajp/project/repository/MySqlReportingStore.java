/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.function.LongFunction;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.utils.Jdbc;

/**
 * Reads historical runs, payment transactions and balances.
 */
public class MySqlReportingStore implements ReportingStore {
    private final Jdbc jdbc;
    private final ParkingSql sql;
    private final long airport;
    private final LongSupplier currentRun;
    private final LongFunction<List<ParkingSession>> loadVisits;
    private final Supplier<List<ParkingSession>> liveVisits;
    private long historyCacheRun;
    private List<ParkingSession> historyCache = List.of();

    MySqlReportingStore(Jdbc jdbc, ParkingSql sql, long airport, LongSupplier currentRun,
                        LongFunction<List<ParkingSession>> loadVisits, Supplier<List<ParkingSession>> liveVisits) {
        this.jdbc = jdbc;
        this.sql = sql;
        this.airport = airport;
        this.currentRun = currentRun;
        this.loadVisits = loadVisits;
        this.liveVisits = liveVisits;
    }

    @Override
    public long runId() {
        return currentRun.getAsLong();
    }

    @Override
    public List<ParkingSession> history(long runId) {
        if (runId == currentRun.getAsLong()) return liveVisits.get();
        if (historyCacheRun != runId) {
            historyCache = List.copyOf(loadVisits.apply(runId));
            historyCacheRun = runId;
        }
        return historyCache;
    }

    @Override
    public List<ReportRun> reportRuns() {
        return sql.reportRuns(airport, row -> {
            String start = row.getString("scenario_start");
            Instant end = Jdbc.instant(row, "simulation_time");
            Instant first = Jdbc.instant(row, "first_request");
            return new ReportRun(row.getLong("run_id"), row.getString("run_name"), end,
                    start == null ? Objects.requireNonNullElse(first, end) : Instant.parse(start));
        });
    }

    @Override
    public FinanceData financeData(long run, Instant from, Instant until, String type) {
        return jdbc.transaction(() -> new FinanceData(
                sql.reportPayments(run, from, until, type, row -> new ReportPayment(row.getLong("payment_transaction_id"),
                        row.getString("transaction_type"), row.getString("payment_method"), row.getBigDecimal("amount"),
                        row.getString("currency_code"), Jdbc.instant(row, "completed_at"), row.getString("plate"))),
                sql.unpaidMonthlyTotals(run, row -> new CurrencyTotal(row.getString("currency_code"),
                        row.getBigDecimal("amount")))));
    }

    @Override
    public List<String> repeatVisitPlates(long run) {
        return sql.repeatVisitPlates(run, row -> row.getString(1));
    }

    @Override
    public VehicleHistory vehicleHistory(long run, String plate) {
        return jdbc.transaction(() -> new VehicleHistory(
                sql.reportVehicleVisits(run, plate, row -> new VehicleHistory.Visit(row.getLong("session_id"),
                        row.getObject("user_id", Long.class), UserType.valueOf(row.getString("user_type_snapshot")),
                        Jdbc.instant(row, "entered_at"), Jdbc.instant(row, "exited_at"), row.getBigDecimal("parking_amount"),
                        row.getString("currency_code"), row.getObject("monthly_bill_id", Long.class))),
                sql.reportVehicleMonthlyPayments(run, plate, row -> new VehicleHistory.MonthlyPayment(row.getLong("record_id"),
                        row.getString("payment_type"), YearMonth.from(row.getObject("billing_month", LocalDate.class)),
                        row.getBigDecimal("amount"), row.getString("currency_code"), Jdbc.instant(row, "paid_at")))));
    }
}
