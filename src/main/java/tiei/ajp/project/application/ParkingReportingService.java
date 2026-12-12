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
import tiei.ajp.project.repository.ParkingDatabase;
import tiei.ajp.project.repository.ParkingDatabase.ReportRun;
import tiei.ajp.project.service.ParkingService;

/** Supplies consistent read models for occupancy and payment reports. */
public class ParkingReportingService {
    private final ParkingService parking;
    private final ParkingDatabase database;

    public ParkingReportingService(ParkingService parking) {
        this.parking = parking;
        database = parking.database();
    }

    public boolean hasSavedRuns() {
        return database != null;
    }

    public List<ReportRun> runs() {
        return database == null ? List.of() : database.reportRuns();
    }

    public ReportRun selectRun(List<ReportRun> runs, ReportRun selection) {
        if (runs.isEmpty()) return null;
        return selection == null ? runs.getFirst()
                : runs.stream().filter(run -> run.id() == selection.id()).findFirst().orElse(runs.getFirst());
    }

    public ParkingReportData parking(ReportRun run, Instant now) {
        synchronized (parking) {
            if (run == null || run.id() == database.runId()) {
                return new ParkingReportData(now, parking.parkingSessions().stream()
                        .map(visit -> visit.exitedAt() == null ? visit.snapshot() : visit).toList());
            }
        }
        return new ParkingReportData(run.at(), database.history(run.id()));
    }

    public FinanceReport finance(ReportRun run, ReportWindow window, String type) {
        var data = database.financeData(run.id(), window.from(), window.until(), type);
        return FinanceReport.calculate(window, data.payments(), data.outstanding());
    }

    public OccupancyReport occupancy(ReportWindow window, String zone, ParkingReportData data) {
        return OccupancyReport.calculate(parking.parkingLayout(), window, zone, data.visits(), data.through());
    }

    public record ParkingReportData(Instant through, List<ParkingSession> visits) {}
}
