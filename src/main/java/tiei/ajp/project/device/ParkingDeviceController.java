/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.device;

import tiei.ajp.project.model.EntryQueueRequest;
import tiei.ajp.project.model.ParkingCharge;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.model.SpaceOccupancy;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.repository.ParkingStore;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Receives device observations and sends barrier and space commands using the parking service.
 */
public class ParkingDeviceController {
    private static final double METERS_PER_SECOND = 10_000 / 3600.0;
    private static final long TRAVEL_BUFFER_SECONDS = 120;

    private final ParkingService parking;
    private final ParkingLayout layout;
    private final Map<String, GateBarrier> entryBarriers = new LinkedHashMap<>();
    private final Map<String, GateBarrier> exitBarriers = new HashMap<>();
    private final Map<String, Long> entryAdmissions = new HashMap<>();
    private final Map<String, Long> exitVisits = new HashMap<>();
    private final Map<Long, String> entryGates = new HashMap<>();
    private final Map<Long, SpaceState> spaces = new HashMap<>();
    private final Set<Long> visitsDrivingToExit = new HashSet<>();
    private final Set<Long> reportedEntryTimeouts = new HashSet<>();
    private final Set<Long> reportedExitTimeouts = new HashSet<>();
    private final List<DeviceAlert> alerts = new CopyOnWriteArrayList<>();

    public ParkingDeviceController(ParkingService parking, ParkingLayout layout) {
        this.parking = Objects.requireNonNull(parking);
        this.layout = Objects.requireNonNull(layout);
    }

    public synchronized void connectGate(String gate, GateBarrier entry, GateBarrier exit) {
        if (!layout.gates().containsKey(gate) || entryBarriers.containsKey(gate)) {
            throw new IllegalArgumentException("Gate is unknown or already connected: " + gate);
        }
        Objects.requireNonNull(entry);
        Objects.requireNonNull(exit);
        entryBarriers.put(gate, entry);
        exitBarriers.put(gate, exit);
    }

    public synchronized void connectSpace(long spaceId, SpaceDevice device) {
        layout.positionOf(spaceId);
        if (spaces.putIfAbsent(spaceId, new SpaceState(Objects.requireNonNull(device))) != null) {
            throw new IllegalArgumentException("Space device is already connected: " + spaceId);
        }
    }

    public synchronized EntryQueueRequest scanEntrance(String gate, ParkingRequest request, ParkingUser user, Instant at) {
        requireEntryGate(gate);
        EntryQueueRequest entry = parking.requestEntryAtGate(request, user, gate, at);
        refreshEntryBarriers();
        return entry;
    }

    public synchronized EntryQueueRequest scanEntrance(String gate, ParkingRequest request, ParkingUser user, Instant at,
                                                       double length, double width, double height) {
        requireEntryGate(gate);
        EntryQueueRequest entry = parking.requestEntryAtGate(request, user, gate, at, new double[]{length, width, height});
        refreshEntryBarriers();
        return entry;
    }

    /**
     * Rebuilds device availability and gate state from stored space flags, alerts and active visits.
     *
     * @param saved the stored state of parking space devices
     */
    public synchronized void restore(List<ParkingStore.SpaceState> saved) {
        for (var item : saved) {
            SpaceState state = requireSpace(item.space());
            state.manuallyDisabled = item.manual();
            var failed = java.util.EnumSet.noneOf(SpaceDevice.Component.class);
            if (item.camera()) failed.add(SpaceDevice.Component.CAMERA);
            if (item.sensor()) failed.add(SpaceDevice.Component.SENSOR);
            state.failed = failed;
            state.device.restore(state.manuallyDisabled || parking.permanentlyClosed(item.space()), failed);
        }
        alerts.addAll(parking.restoreDeviceAlerts());
        for (var alert : alerts) {
            if (alert.sessionId() == null) continue;
            if (alert.type() == DeviceAlert.Type.ENTRY_TRAVEL_TIMEOUT) reportedEntryTimeouts.add(alert.sessionId());
            if (alert.type() == DeviceAlert.Type.EXIT_TRAVEL_TIMEOUT) reportedExitTimeouts.add(alert.sessionId());
        }
        for (var entry : parking.entryQueueRequests()) {
            if (entry.sessionId() == null) continue;
            var visit = parking.findSession(entry.sessionId());
            if (visit.status() == ParkingSession.Status.EXITED) continue;
            if (visit.status() == ParkingSession.Status.ENTERED) entryGates.put(visit.id(), entry.gateCode());
            if (visit.status() == ParkingSession.Status.LEFT_SPACE) visitsDrivingToExit.add(visit.id());
            if ((visit.status() == ParkingSession.Status.AT_EXIT || visit.status() == ParkingSession.Status.PAID)
                    && visit.exitGateCode() != null) {
                exitVisits.put(visit.exitGateCode(), visit.id());
                if (visit.status() == ParkingSession.Status.PAID)
                    requireExitGate(visit.exitGateCode()).openFor(visit.plate());
            }
        }
        refreshEntryBarriers();
    }

    public synchronized void clearRun() {
        entryBarriers.values().forEach(GateBarrier::close);
        exitBarriers.values().forEach(GateBarrier::close);
        entryAdmissions.clear();
        exitVisits.clear();
        entryGates.clear();
        visitsDrivingToExit.clear();
        reportedEntryTimeouts.clear();
        reportedExitTimeouts.clear();
        alerts.clear();
        var closed = parking.permanentlyClosedSpaces();
        for (var entry : spaces.entrySet()) {
            SpaceState state = entry.getValue();
            state.manuallyDisabled = false;
            state.failed = Set.of();
            state.device.restore(closed.contains(entry.getKey()), Set.of());
        }
    }

    public synchronized void crossEntrance(String gate, String plate, Instant at) {
        GateBarrier barrier = requireEntryGate(gate);
        ParkingSession visit = parking.findActiveSessionByPlate(plate);
        if (!Objects.equals(entryAdmissions.get(gate), visit.id()) || parking.spaceUnavailable(visit.spaceId())) {
            throw new IllegalStateException("Entrance is closed for this vehicle");
        }
        parking.confirmEntry(visit.id(), at);
        entryGates.put(visit.id(), gate);
        entryAdmissions.remove(gate);
        barrier.close();
        refreshEntryBarriers();
    }

    /**
     * Confirms the observed occupancy and ends the vehicle's entrance travel tracking.
     *
     * @param spaceId the parking space identifier
     * @param plate the vehicle registration plate
     * @param at the observed parking time
     */
    public synchronized void spaceArrival(long spaceId, String plate, Instant at) {
        requireSpace(spaceId);
        ParkingSession visit = parking.findActiveSessionByPlate(plate);
        parking.confirmParking(visit.id(), spaceId, at);
        checkEntryTravel(visit, at);
        entryGates.remove(visit.id());
        resolveAlerts(DeviceAlert.Type.ENTRY_TRAVEL_TIMEOUT, visit.id(), at);
        visitsDrivingToExit.remove(visit.id());
    }

    /**
     * Closes the occupancy and starts tracking the vehicle's trip to the exit.
     *
     * @param spaceId the parking space identifier
     * @param plate the vehicle registration plate
     * @param at the observed departure time
     */
    public synchronized void spaceDeparture(long spaceId, String plate, Instant at) {
        requireSpace(spaceId);
        ParkingSession visit = parking.findActiveSessionByPlate(plate);
        parking.confirmSpaceDeparture(visit.id(), spaceId, at);
        visitsDrivingToExit.add(visit.id());
        reportedExitTimeouts.remove(visit.id());
        refreshEntryBarriers();
    }

    public synchronized long scanExit(String gate, String plate, Instant at) {
        requireExitGate(gate);
        ParkingSession visit = parking.findActiveSessionByPlate(plate);
        Long current = exitVisits.get(gate);
        if (Objects.equals(current, visit.id())) {
            return visit.id();
        }
        if (current != null || exitVisits.containsValue(visit.id())) {
            throw new IllegalStateException("The exit lane or vehicle already has a pending settlement");
        }
        parking.confirmExitArrival(visit.id(), gate, at);
        checkExitTravel(visit, gate, at);
        resolveAlerts(DeviceAlert.Type.EXIT_TRAVEL_TIMEOUT, visit.id(), at);
        visitsDrivingToExit.remove(visit.id());
        exitVisits.put(gate, visit.id());
        return visit.id();
    }

    public synchronized ParkingCharge exitCharge(String gate) {
        return parking.exitCharge(exitVisit(gate));
    }

    public synchronized void settleExit(String gate, BigDecimal electronicAmount, Instant at) {
        settleExit(gate, electronicAmount, at, null);
    }

    public synchronized void settleExit(String gate, BigDecimal electronicAmount, Instant at, String paymentMethod) {
        GateBarrier barrier = requireExitGate(gate);
        long sessionId = exitVisit(gate);
        ParkingSession visit = parking.findSession(sessionId);
        if (visit.status() == ParkingSession.Status.PAID) {
            return;
        }
        BigDecimal due = parking.exitCharge(sessionId).electronicPaymentAtExit();
        if (due.compareTo(Objects.requireNonNull(electronicAmount)) != 0) {
            throw new IllegalArgumentException("Electronic payment does not equal the amount due");
        }
        parking.confirmPayment(sessionId, at, paymentMethod);
        barrier.openFor(visit.plate());
    }

    public synchronized void crossExit(String gate, String plate, Instant at) {
        GateBarrier barrier = requireExitGate(gate);
        ParkingSession visit = parking.findActiveSessionByPlate(plate);
        if (!Objects.equals(exitVisits.get(gate), visit.id()) || visit.status() != ParkingSession.Status.PAID) {
            throw new IllegalStateException("Exit is closed for this vehicle");
        }
        parking.confirmExit(visit.id(), at);
        exitVisits.remove(gate);
        entryGates.remove(visit.id());
        reportedEntryTimeouts.remove(visit.id());
        reportedExitTimeouts.remove(visit.id());
        barrier.close();
        refreshEntryBarriers();
    }

    public synchronized void setSpaceEnabled(long spaceId, boolean enabled, Instant at) {
        Objects.requireNonNull(at);
        SpaceState state = requireSpace(spaceId);
        state.manuallyDisabled = !enabled;
        updateAvailability(spaceId, state, at);
    }

    public synchronized void setSpacesEnabled(List<Long> spaceIds, boolean enabled, Instant at) {
        var affected = new java.util.ArrayList<Long>();
        for (long spaceId : spaceIds) {
            SpaceState state = requireSpace(spaceId);
            state.manuallyDisabled = !enabled;
            boolean usable = enabled && state.failed.isEmpty()
                    && !parking.permanentlyClosed(spaceId);
            if (!enabled || usable) affected.add(spaceId);
            state.device.setEnabled(usable);
        }
        parking.setSpacesUnavailable(affected, !enabled, at);
        parking.recordSpaceStates(spaceIds, !enabled, at);
        refreshEntryBarriers();
    }

    /**
     * Updates a space's fault state and reconciles its outstanding component alerts after a self-test.
     *
     * @param spaceId the parking space identifier
     * @param failed the components that failed the latest self-test
     * @param at the time the device reports the result
     */
    public synchronized void reportSpaceSelfTest(long spaceId, Set<SpaceDevice.Component> failed, Instant at) {
        Objects.requireNonNull(at);
        SpaceState state = requireSpace(spaceId);
        Set<SpaceDevice.Component> failures = Set.copyOf(failed);
        for (SpaceDevice.Component component : SpaceDevice.Component.values()) {
            if (failures.contains(component) && !state.failed.contains(component)) {
                addAlert(new DeviceAlert(DeviceAlert.Type.DEVICE_FAULT, spaceId, null, component, at));
            } else if (!failures.contains(component) && state.failed.contains(component)) {
                resolveDeviceFault(spaceId, component, at);
            }
        }
        state.failed = failures;
        updateAvailability(spaceId, state, at);
    }

    // The dashboard reads alert history while holding the parking service lock.
    // Device events may hold the controller lock while waiting for that service.
    public List<DeviceAlert> alerts() {
        return List.copyOf(alerts);
    }

    /**
     * Runs time-dependent checks after device observations for the current time are processed.
     *
     * @param at the simulation time at which to check open deadlines
     */
    public synchronized void checkDeadlines(Instant at) {
        parking.checkMoveDeadlines(at);
        parking.checkParkingOverstays(at);
        for (long id : entryGates.keySet()) {
            var visit = parking.findSession(id);
            if (visit.status() == ParkingSession.Status.ENTERED) {
                checkEntryTravel(visit, at);
            }
        }
        for (long id : visitsDrivingToExit) {
            var visit = parking.findSession(id);
            if (visit.status() != ParkingSession.Status.EXITED) {
                checkExitTravel(visit, null, at);
            }
        }
    }

    private void checkEntryTravel(ParkingSession visit, Instant at) {
        String gate = entryGates.get(visit.id());
        if (gate != null && !reportedEntryTimeouts.contains(visit.id())) {
            double distance = layout.drivingDistanceToSpaceMeters(gate, visit.spaceId());
            if (at.isAfter(visit.enteredAt().plus(travelTime(distance)))) {
                reportedEntryTimeouts.add(visit.id());
                addAlert(new DeviceAlert(DeviceAlert.Type.ENTRY_TRAVEL_TIMEOUT, visit.spaceId(), visit.id(), null, at));
            }
        }
    }

    private void checkExitTravel(ParkingSession visit, String gate, Instant at) {
        if (reportedExitTimeouts.contains(visit.id()) || !visitsDrivingToExit.contains(visit.id())) {
            return;
        }
        SpaceOccupancy previous = visit.lastOccupancy();
        long spaceId = previous.spaceId();
        double distance = gate == null
                ? layout.gates().keySet().stream().mapToDouble(code -> layout.drivingDistanceToSpaceMeters(code, spaceId))
                .max().orElseThrow()
                : layout.drivingDistanceToSpaceMeters(gate, spaceId);
        if (at.isAfter(previous.leftAt().plus(travelTime(distance)))) {
            reportedExitTimeouts.add(visit.id());
            addAlert(new DeviceAlert(DeviceAlert.Type.EXIT_TRAVEL_TIMEOUT, spaceId, visit.id(), null, at));
        }
    }

    private static Duration travelTime(double meters) {
        return Duration.ofSeconds(TRAVEL_BUFFER_SECONDS + (long) Math.ceil(meters / METERS_PER_SECOND));
    }

    /**
     * Combines manual closures and equipment faults before updating the service and device.
     *
     * @param spaceId the parking space identifier
     * @param state the space's manual and fault state
     * @param at the effective time of the availability change
     */
    private void updateAvailability(long spaceId, SpaceState state, Instant at) {
        boolean enabled = !state.manuallyDisabled && state.failed.isEmpty();
        if (parking.permanentlyClosed(spaceId)) enabled = false;
        parking.setSpaceUnavailable(spaceId, !enabled, at);
        parking.recordSpaceState(spaceId, state.manuallyDisabled, state.failed.contains(SpaceDevice.Component.CAMERA),
                state.failed.contains(SpaceDevice.Component.SENSOR), at);
        state.device.setEnabled(enabled);
        refreshEntryBarriers();
    }

    private void resolveDeviceFault(long spaceId, SpaceDevice.Component component, Instant at) {
        alerts.stream().filter(alert -> alert.active() && alert.type() == DeviceAlert.Type.DEVICE_FAULT
                        && alert.spaceId() == spaceId && alert.component() == component)
                .forEach(alert -> resolveAlert(alert, at));
    }

    private void resolveAlerts(DeviceAlert.Type type, long sessionId, Instant at) {
        alerts.stream().filter(alert -> alert.active() && alert.type() == type
                        && Objects.equals(alert.sessionId(), sessionId))
                .forEach(alert -> resolveAlert(alert, at));
    }

    private void addAlert(DeviceAlert alert) {
        parking.recordDeviceAlert(alert);
        alerts.add(alert);
    }

    private void resolveAlert(DeviceAlert alert, Instant at) {
        alert.resolve(at);
        parking.recordDeviceAlert(alert);
    }

    private void refreshEntryBarriers() {
        Map<String, EntryQueueRequest> nextByGate = new LinkedHashMap<>();
        for (EntryQueueRequest entry : parking.reservedEntryRequests()) {
            if (!entryBarriers.containsKey(entry.gateCode())) {
                continue;
            }
            ParkingSession visit = parking.findSession(entry.sessionId());
            if (visit.status() == ParkingSession.Status.RESERVED && !parking.spaceUnavailable(visit.spaceId())) {
                // A driver already cleared to cross keeps the lane as long as their space is usable.
                if (Objects.equals(entryAdmissions.get(entry.gateCode()), entry.sessionId())) {
                    nextByGate.put(entry.gateCode(), entry);
                } else {
                    nextByGate.putIfAbsent(entry.gateCode(), entry);
                }
            }
        }
        for (var lane : entryBarriers.entrySet()) {
            String gate = lane.getKey();
            EntryQueueRequest next = nextByGate.get(gate);
            if (next == null) {
                if (entryAdmissions.remove(gate) != null) {
                    lane.getValue().close();
                }
            } else if (!Objects.equals(entryAdmissions.put(gate, next.sessionId()), next.sessionId())) {
                lane.getValue().openFor(next.request().licensePlate());
            }
        }
    }

    private long exitVisit(String gate) {
        requireExitGate(gate);
        Long visit = exitVisits.get(gate);
        if (visit == null) {
            throw new IllegalStateException("No vehicle is waiting at this exit");
        }
        return visit;
    }

    private GateBarrier requireEntryGate(String gate) {
        return requireBarrier(entryBarriers, gate);
    }

    private GateBarrier requireExitGate(String gate) {
        return requireBarrier(exitBarriers, gate);
    }

    private static GateBarrier requireBarrier(Map<String, GateBarrier> barriers, String gate) {
        GateBarrier barrier = barriers.get(gate);
        if (barrier == null) {
            throw new IllegalArgumentException("Gate is not connected: " + gate);
        }
        return barrier;
    }

    private SpaceState requireSpace(long spaceId) {
        SpaceState state = spaces.get(spaceId);
        if (state == null) {
            throw new IllegalArgumentException("Space device is not connected: " + spaceId);
        }
        return state;
    }

    private static class SpaceState {
        private final SpaceDevice device;
        private boolean manuallyDisabled;
        private Set<SpaceDevice.Component> failed = Set.of();

        private SpaceState(SpaceDevice device) {
            this.device = device;
        }
    }
}
