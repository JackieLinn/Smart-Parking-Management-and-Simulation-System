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

/** Supplies consistent read models for occupancy and payment reports. */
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

    public long currentRunId() {
        return store == null ? 0 : store.runId();
    }

    public ReportRun selectRun(List<ReportRun> runs, ReportRun selection) {
        if (runs.isEmpty()) return null;
        return selection == null ? runs.getFirst()
                : runs.stream().filter(run -> run.id() == selection.id()).findFirst().orElse(runs.getFirst());
    }

    public ParkingReportData parking(ReportRun run, Instant now) {
        synchronized (parking) {
            if (run == null || run.id() == store.runId()) {
                return new ParkingReportData(now, parking.parkingSessions().stream()
                        .map(visit -> visit.exitedAt() == null ? visit.snapshot() : visit).toList());
            }
        }
        return new ParkingReportData(run.at(), store.history(run.id()));
    }

    public FinanceReport finance(ReportRun run, ReportWindow window, String type) {
        var data = store.financeData(run.id(), window.from(), window.until(), type);
        return FinanceReport.calculate(window, data.payments(), data.outstanding());
    }

    public List<String> repeatVisitPlates(ReportRun run) {
        return store.repeatVisitPlates(run.id());
    }

    public VehicleHistory vehicleHistory(ReportRun run, String plate) {
        return store.vehicleHistory(run.id(), plate.strip());
    }

    public OccupancyReport occupancy(ReportWindow window, String zone, ParkingReportData data) {
        return OccupancyReport.calculate(parking.parkingLayout(), window, zone, data.visits(), data.through());
    }

    public record ParkingReportData(Instant through, List<ParkingSession> visits) {}
}
