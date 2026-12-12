/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import tiei.ajp.project.device.DeviceAlert;
import tiei.ajp.project.model.*;

/**
 * Persists parking operations and restores the operational state of a run.
 */
public interface ParkingStore extends ParkingTransactions {
    ParkingLayout layout();

    List<PatrolOfficer> officers();

    ParkingPricing pricing() throws IOException;

    ZoneId timeZone();

    Set<Long> closedSpaces();

    boolean isClosed(long space);

    ParkingSessionRepository sessions();

    SecurityIncidentRepository incidents();

    ParkingSession activeVisit(String plate);

    List<ParkingSession> activeVisits();

    long runId();

    void begin(String name, Instant at, int scale, int count, long seed, String config);

    void finishManualRun();

    void manualArrival(Instant at);

    void manualProgress(Instant at);

    ParkingUser onboard(ParkingUser user, ParkingRequest request, double[] dimensions);

    long addRequest(ParkingRequest request, ParkingUser user, String gate, Instant at, double[] dimensions);

    long addSession(long entry, String gate, ParkingRequest request, ParkingUser user, long space,
                    Instant requestedAt, Instant assignedAt);

    List<EntryQueueRequest> restoreRequests();

    List<TransportPassPayment> restorePasses();

    List<MonthlyParkingBill> restoreBills();

    List<ZoneOccupancyAlert> restoreZoneAlerts(int threshold);

    List<DeviceAlert> restoreDeviceAlerts();

    List<PatrolAlert> restorePatrolAlerts();

    void bill(MonthlyParkingBill bill);

    void pass(TransportPassPayment pass);

    void zoneAlert(ZoneOccupancyAlert alert, int threshold);

    void deviceAlert(DeviceAlert alert);

    void overstay(long session, ParkingPenalty penalty);

    void resolveOverstay(long session, Instant at);

    void patrolAlertReport(PatrolAlert.Key alert, PatrolAlert.Report report);

    void spaceState(long space, boolean manual, boolean camera, boolean sensor, Instant at);

    void spaceStates(List<Long> spaces, boolean disabled, Instant at);

    class SpaceState {
        private final long space;
        private final boolean manual;
        private final boolean camera;
        private final boolean sensor;

        SpaceState(long space, boolean manual, boolean camera, boolean sensor) {
            this.space = space;
            this.manual = manual;
            this.camera = camera;
            this.sensor = sensor;
        }

        public long space() {
            return space;
        }

        public boolean manual() {
            return manual;
        }

        public boolean camera() {
            return camera;
        }

        public boolean sensor() {
            return sensor;
        }
    }
}
