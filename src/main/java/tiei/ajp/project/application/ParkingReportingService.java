/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.application;

import java.time.Instant;
import java.util.List;

import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.repository.ReportingStore;
import tiei.ajp.project.repository.ReportingStore.ReportRun;
import tiei.ajp.project.repository.ReportingStore.VehicleHistory;
import tiei.ajp.project.service.ParkingService;

/**
 * Supplies consistent read models for occupancy and payment reports.
 */
public class ParkingReportingService {
    private final ParkingService parking;
    private final ReportingStore store;

    public ParkingReportingService(ParkingService parking, ReportingStore store) {
        this.parking = parking;
        this.store = store;
    }

    public boolean hasSavedRuns() {
        return store != null;
    }

    public List<ReportRun> runs() {
        return store == null ? List.of() : store.reportRuns();
    }

    /**
     * Returns the current persisted run ID, or zero when no run is open.
     *
     * @return the current run ID, or zero when there is no open run
     */
    public long currentRunId() {
        return store == null ? 0 : store.runId();
    }

    /**
     * Preserves an existing selection by ID when it is still available and otherwise selects the newest run in the list.
     *
     * @param runs the reportable runs, ordered newest first
     * @param selection the previous selection, or {@code null} to select the newest run
     * @return the requested run if available, otherwise the newest run, or {@code null} if the list is empty
     */
    public ReportRun selectRun(List<ReportRun> runs, ReportRun selection) {
        if (runs.isEmpty()) return null;
        return selection == null ? runs.getFirst()
                : runs.stream().filter(run -> run.id() == selection.id()).findFirst().orElse(runs.getFirst());
    }

    /**
     * Captures active visits under the parking lock and uses stored visit history for earlier runs.
     *
     * @param run the selected run, or {@code null} for the live view
     * @param now the time through which the live data is reported
     * @return the visit snapshots and the effective reporting cutoff
     */
    public ParkingReportData parking(ReportRun run, Instant now) {
        synchronized (parking) {
            if (run == null || run.id() == store.runId()) {
                return new ParkingReportData(now, parking.parkingSessions().stream()
                        .map(visit -> visit.exitedAt() == null ? visit.snapshot() : visit).toList());
            }
        }
        return new ParkingReportData(run.at(), store.history(run.id()));
    }

    /**
     * Aggregates approved transactions in the selected window and includes outstanding balances for the run.
     *
     * @param run the selected simulation run
     * @param window the reporting interval and bucket width
     * @param type the payment type filter, or {@code null} for all types
     * @return the payments, totals and time series for the selection
     */
    public FinanceReport finance(ReportRun run, ReportWindow window, String type) {
        var data = store.financeData(run.id(), window.from(), window.until(), type);
        return FinanceReport.calculate(window, data.payments(), data.outstanding());
    }

    /**
     * Lists plates with multiple recorded entries in the selected run.
     *
     * @param run the run in which to find repeated entries
     * @return the plates with two or more recorded entries in that run
     */
    public List<String> repeatVisitPlates(ReportRun run) {
        return store.repeatVisitPlates(run.id());
    }

    /**
     * Reads the selected plate's visits and linked financial records for the selected run.
     *
     * @param run the run to search for this plate
     * @param plate the vehicle registration plate
     * @return the plate's visits and associated monthly records
     */
    public VehicleHistory vehicleHistory(ReportRun run, String plate) {
        return store.vehicleHistory(run.id(), plate.strip());
    }

    public OccupancyReport occupancy(ReportWindow window, String zone, ParkingReportData data) {
        return OccupancyReport.calculate(parking.parkingLayout(), window, zone, data.visits(), data.through());
    }

    public record ParkingReportData(Instant through, List<ParkingSession> visits) {
    }
}
