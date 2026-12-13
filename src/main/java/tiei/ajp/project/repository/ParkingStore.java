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

    /**
     * Loads the tariff for the open run or the configured default when a run has yet to start.
     *
     * @return the applicable parking rates and settlement policies
     * @throws IOException if the pricing data cannot be loaded
     */
    ParkingPricing pricing() throws IOException;

    /**
     * Returns the airport time zone used for schedules and billing.
     *
     * @return the airport's local time zone
     */
    ZoneId timeZone();

    /**
     * Returns the layout IDs of spaces marked closed in the airport inventory.
     *
     * @return the IDs of spaces closed in the airport inventory
     */
    Set<Long> closedSpaces();

    boolean isClosed(long space);

    ParkingSessionRepository sessions();

    SecurityIncidentRepository incidents();

    /**
     * Looks up the current visit for a plate, with a null result when the plate has no active visit.
     *
     * @param plate the vehicle registration plate
     * @return the active visit for the plate, or {@code null}
     */
    ParkingSession activeVisit(String plate);

    /**
     * Returns visits that have yet to complete their exit.
     *
     * @return the visits whose exit is still pending
     */
    List<ParkingSession> activeVisits();

    long runId();

    /**
     * Opens a new run and stores the layout fingerprint, settings and simulated start time.
     *
     * @param name the run's display name
     * @param at the simulated start instant
     * @param scale the number of simulated seconds per real second
     * @param count the planned number of visits
     * @param seed the random seed for the run
     * @param config the serialized scenario settings for this run
     */
    void begin(String name, Instant at, int scale, int count, long seed, String config);

    void finishManualRun();

    void manualArrival(Instant at);

    void manualProgress(Instant at);

    /**
     * Resolves the account used by an arriving vehicle and stores registration details where applicable.
     *
     * @param user the identified account, or {@code null} for an occasional visit
     * @param request the vehicle's parking request
     * @param dimensions the vehicle length, width and height in meters, in that order
     * @return the resolved account, or {@code null} for an occasional user
     */
    ParkingUser onboard(ParkingUser user, ParkingRequest request, double[] dimensions);

    /**
     * Persists an entrance scan and returns its request ID.
     *
     * @param request the vehicle's parking request
     * @param user the identified account, or {@code null} for an occasional visit
     * @param gate the scanning entrance gate
     * @param at the time of the entrance scan
     * @param dimensions the vehicle length, width and height in meters, in that order
     * @return the identifier of the saved entrance request
     */
    long addRequest(ParkingRequest request, ParkingUser user, String gate, Instant at, double[] dimensions);

    /**
     * Creates a visit linked to an entry request and its assigned space.
     *
     * @param entry the saved entrance request identifier
     * @param gate the entrance gate assigned to the visit
     * @param request the vehicle's parking request
     * @param user the identified account, or {@code null} for an occasional visit
     * @param space the assigned parking space ID
     * @param requestedAt the entrance scan time
     * @param assignedAt the time the space was allocated
     * @return the identifier of the new parking session
     */
    long addSession(long entry, String gate, ParkingRequest request, ParkingUser user, long space,
                    Instant requestedAt, Instant assignedAt);

    /**
     * Reloads the saved entry requests in entrance scan order.
     *
     * @return the persisted entrance requests in scan order
     */
    List<EntryQueueRequest> restoreRequests();

    /**
     * Loads the run's transport pass purchases for reuse during playback.
     *
     * @return the transport passes purchased during the run
     */
    List<TransportPassPayment> restorePasses();

    /**
     * Loads the employee monthly bills and their recorded debit times.
     *
     * @return the saved employee monthly bills
     */
    List<MonthlyParkingBill> restoreBills();

    /**
     * Loads warning periods for the specified occupancy threshold.
     *
     * @param threshold the occupancy threshold percentage
     * @return the saved alert periods for the threshold
     */
    List<ZoneOccupancyAlert> restoreZoneAlerts(int threshold);

    /**
     * Loads the run's device faults and travel-timeout alerts.
     *
     * @return the saved device faults and vehicle travel timeouts
     */
    List<DeviceAlert> restoreDeviceAlerts();

    /**
     * Loads patrol notifications, including any reports already submitted.
     *
     * @return the saved patrol notifications and reports
     */
    List<PatrolAlert> restorePatrolAlerts();

    /**
     * Stores an employee's monthly total, visit links and debit when recorded.
     *
     * @param bill the employee's monthly bill
     */
    void bill(MonthlyParkingBill bill);

    /**
     * Stores the monthly pass and the corresponding purchase transaction.
     *
     * @param pass the vehicle's monthly pass payment
     */
    void pass(TransportPassPayment pass);

    /**
     * Records the opening or resolution of a zone threshold alert.
     *
     * @param alert the recorded alert and its current state
     * @param threshold the occupancy threshold percentage
     */
    void zoneAlert(ZoneOccupancyAlert alert, int threshold);

    /**
     * Records the opening or resolution of a device or travel-timeout alert.
     *
     * @param alert the fault or travel-timeout alert with its current resolution status
     */
    void deviceAlert(DeviceAlert alert);

    /**
     * Records the notification raised when a visit exceeds its declared stay.
     *
     * @param session the ID of the visit that overstayed
     * @param penalty the penalty linked to this occupancy or violation
     */
    void overstay(long session, ParkingPenalty penalty);

    /**
     * Closes the active overstay alert when the occupancy ends.
     *
     * @param session the ID of the visit whose alert is being closed
     * @param at the time the alert cleared
     */
    void resolveOverstay(long session, Instant at);

    /**
     * Stores the report linked to a patrol notification.
     *
     * @param alert the key linking the report to its notification
     * @param report the officer's submitted follow-up
     */
    void patrolAlertReport(PatrolAlert.Key alert, PatrolAlert.Report report);

    /**
     * Stores a space's manual closure and device fault flags.
     *
     * @param space the affected space identifier
     * @param manual whether an operator manually disabled the space
     * @param camera whether the space camera has failed
     * @param sensor whether the space sensor has failed
     * @param at the effective time of the change
     */
    void spaceState(long space, boolean manual, boolean camera, boolean sensor, Instant at);

    /**
     * Updates manual closures for multiple spaces in one operation.
     *
     * @param spaces the affected space identifiers
     * @param disabled whether the spaces are manually closed
     * @param at the effective time of the batch change
     */
    void spaceStates(List<Long> spaces, boolean disabled, Instant at);

    /**
     * Carries the closure and equipment flags needed to rebuild a space's availability.
     */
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
