/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import tiei.ajp.project.model.MonthlyParkingBill;
import tiei.ajp.project.model.ParkingCharge;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingPenalty;
import tiei.ajp.project.model.ParkingPricing;
import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.model.EntryQueueRequest;
import tiei.ajp.project.model.PatrolAlert;
import tiei.ajp.project.model.PatrolMessage;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.SpaceOccupancy;
import tiei.ajp.project.model.TransportPassPayment;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.model.ZoneOccupancy;
import tiei.ajp.project.model.ZoneOccupancyAlert;
import tiei.ajp.project.repository.ParkingSessionRepository;
import tiei.ajp.project.repository.ParkingStore;
import tiei.ajp.project.repository.ParkingStore.SpaceState;
import tiei.ajp.project.device.DeviceAlert;
import tiei.ajp.project.repository.SecurityIncidentRepository;
import tiei.ajp.project.utils.ParkingPricingLoader;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Coordinates space allocation and parking events. The session validates state transitions and the repository saves the results.
 */
public class ParkingService {
    private final ParkingLayout layout;
    private final ZoneOccupancyMonitor occupancy;
    private final List<ParkingSpace> spaces;
    private final Map<Long, ParkingSpace> spacesById;
    private final ParkingAllocation allocation;
    private final Map<Long, ParkingSession> wronglyParked = new LinkedHashMap<>();
    private final Map<PatrolAlert.Key, PatrolAlert> patrolAlerts = new LinkedHashMap<>();
    private final Map<Long, PatrolAlert.Key> activeOverstays = new HashMap<>();
    private final PriorityQueue<OverstayCheck> overstayChecks =
            new PriorityQueue<>(Comparator.comparing(OverstayCheck::limit).thenComparingLong(check -> check.session.id()));
    private final ParkingSessionRepository sessions;
    private final WrongParkingService wrongParking;
    private final List<PatrolOfficer> officers;
    private final ParkingPricing pricing;
    private final ParkingPricingService pricingService;
    private final ParkingBillingService billing;
    private final ZoneId billingZone;
    private final ParkingEntryQueue entryQueue = new ParkingEntryQueue();
    private final Set<Long> unavailableSpaces = new HashSet<>();
    private ParkingStore store;
    private boolean automaticRun;

    public ParkingService(ParkingStore store) throws java.io.IOException {
        this(store.layout(), store.layout().spaces(), store.sessions(), store.incidents(),
                store.officers(), Duration.ofMinutes(3), store.pricing(), null, store.timeZone());
        this.store = store;
        unavailableSpaces.addAll(store.closedSpaces());
    }

    public long runId() {
        return store == null ? 0 : store.runId();
    }

    public ZoneId billingZone() {
        return billingZone;
    }

    public Duration transportStayLimit() {
        return pricing.includedStayPerVisit();
    }

    public long defaultPatrolOfficerId() {
        return store == null ? 1L : officers.getFirst().id();
    }

    public boolean permanentlyClosed(long spaceId) {
        return store != null && store.isClosed(spaceId);
    }

    public Set<Long> permanentlyClosedSpaces() {
        return store == null ? Set.of() : store.closedSpaces();
    }

    public List<DeviceAlert> restoreDeviceAlerts() {
        return store.restoreDeviceAlerts();
    }

    public void recordSpaceStates(List<Long> spaces, boolean disabled, Instant at) {
        if (store != null) store.spaceStates(spaces, disabled, at);
    }

    /**
     * Starts a persisted run and clears queue, occupancy and billing state from the previous run.
     *
     * @param at the simulated start of the new run
     * @param scale the number of simulated seconds per real second
     * @param count the planned number of visits
     * @param seed the random seed for the run
     * @param config the serialized scenario settings for this run
     */
    public synchronized void beginAutomaticRun(Instant at, int scale, int count, long seed, String config) {
        if (store == null) return;
        if (manualRun) store.finishManualRun();
        store.begin("Automatic traffic", at, scale, count, seed, config);
        automaticRun = true;
        manualRun = false;
        entryQueue.clear();
        clearOccupancy();
        billing.clearVisits();
        billing.restore(List.of(), List.of());
        unavailableSpaces.clear();
        unavailableSpaces.addAll(store.closedSpaces());
    }

    public void resumeAutomaticRun() {
        automaticRun = true;
        manualRun = false;
    }

    public synchronized void finishAutomaticRun(boolean complete) {
        if (complete) automaticRun = false;
    }

    /**
     * Restores the entrance queue, billing records, alerts and unavailable spaces for the open run.
     *
     * @param states the saved closure and fault flags by space
     */
    public void restoreDatabaseState(List<SpaceState> states) {
        manualRun = true;
        for (var entry : store.restoreRequests()) addEntry(entry);
        billing.restore(store.restoreBills(), store.restorePasses());
        occupancy.restore(store.restoreZoneAlerts(80), store.restoreZoneAlerts(90));
        for (var alert : store.restorePatrolAlerts()) {
            patrolAlerts.put(alert.key(), alert);
            if (alert.key().type() == PatrolAlert.Type.PARKING_OVERSTAY && alert.clearedAt() == null) {
                activeOverstays.put(alert.key().sessionId(), alert.key());
            }
        }
        for (var state : states) {
            if (state.manual() || state.camera() || state.sensor()) unavailableSpaces.add(state.space());
        }
    }

    public synchronized void recordDeviceAlert(DeviceAlert alert) {
        var key = alert.patrolKey();
        if (key != null) updatePatrolAlert(key, alert.resolvedAt());
        if (store != null) store.deviceAlert(alert);
    }

    private void updatePatrolAlert(PatrolAlert.Key key, Instant clearedAt) {
        patrolAlerts.compute(key, (ignored, existing) -> existing == null
                ? new PatrolAlert(key, clearedAt, null) : existing.clear(clearedAt));
    }

    public void recordSpaceState(long space, boolean manual, boolean camera, boolean sensor, Instant at) {
        if (store != null) {
            ensureManualRun(at);
            store.spaceState(space, manual, camera, sensor, at);
        }
    }

    private boolean manualRun;

    private void clearOccupancy() {
        occupancy.clear();
        wronglyParked.clear();
        overstayChecks.clear();
        patrolAlerts.clear();
        activeOverstays.clear();
    }

    private synchronized void ensureManualRun(Instant at) {
        if (store.runId() == 0 || !automaticRun && !manualRun) {
            if (store.runId() != 0) {
                entryQueue.clear();
                clearOccupancy();
                billing.clearVisits();
                billing.restore(List.of(), List.of());
            }
            store.begin("Manual parking", at, 1, 0, 0, "{}");
            manualRun = true;
        }
    }

    public ParkingService(ParkingLayout layout, ParkingSessionRepository sessions,
                          SecurityIncidentRepository incidents, List<PatrolOfficer> officers,
                          Duration moveGracePeriod, BigDecimal wrongParkingFine) {
        this(layout, layout.spaces(), sessions, incidents, officers, moveGracePeriod,
                ParkingPricingLoader.loadDefault(), Objects.requireNonNull(wrongParkingFine));
    }

    public ParkingService(ParkingLayout layout, ParkingSessionRepository sessions,
                          SecurityIncidentRepository incidents, List<PatrolOfficer> officers,
                          Duration moveGracePeriod, ParkingPricing pricing) {
        this(layout, layout.spaces(), sessions, incidents, officers, moveGracePeriod, pricing, null);
    }

    public ParkingService(List<ParkingSpace> spaces, ParkingSessionRepository sessions,
                          SecurityIncidentRepository incidents, List<PatrolOfficer> officers,
                          Duration moveGracePeriod, BigDecimal wrongParkingFine) {
        this(null, spaces, sessions, incidents, officers, moveGracePeriod,
                ParkingPricingLoader.loadDefault(), Objects.requireNonNull(wrongParkingFine));
    }

    public ParkingService(List<ParkingSpace> spaces, ParkingSessionRepository sessions,
                          SecurityIncidentRepository incidents, List<PatrolOfficer> officers,
                          Duration moveGracePeriod) {
        this(null, spaces, sessions, incidents, officers, moveGracePeriod, ParkingPricingLoader.loadDefault(), null);
    }

    private ParkingService(ParkingLayout layout, List<ParkingSpace> spaces, ParkingSessionRepository sessions,
                           SecurityIncidentRepository incidents, List<PatrolOfficer> officers,
                           Duration moveGracePeriod, ParkingPricing pricing, BigDecimal wrongParkingFineOverride) {
        this(layout, spaces, sessions, incidents, officers, moveGracePeriod, pricing, wrongParkingFineOverride,
                ZoneId.of("Asia/Shanghai"));
    }

    private ParkingService(ParkingLayout layout, List<ParkingSpace> spaces, ParkingSessionRepository sessions,
                           SecurityIncidentRepository incidents, List<PatrolOfficer> officers,
                           Duration moveGracePeriod, ParkingPricing pricing, BigDecimal wrongParkingFineOverride,
                           ZoneId billingZone) {
        this.layout = layout;
        this.spaces = List.copyOf(spaces);
        Map<Long, ParkingSpace> indexedSpaces = new HashMap<>();
        this.spaces.forEach(space -> indexedSpaces.put(space.id(), space));
        spacesById = Map.copyOf(indexedSpaces);
        allocation = new ParkingAllocation(layout, this.spaces, spacesById, unavailableSpaces);
        this.sessions = sessions;
        this.officers = List.copyOf(officers);
        this.pricing = Objects.requireNonNull(pricing, "Pricing is required");
        this.pricingService = new ParkingPricingService(pricing);
        var existingSessions = sessions.findAll();
        this.billingZone = billingZone;
        this.billing = new ParkingBillingService(pricing, existingSessions, billingZone);
        BigDecimal wrongParkingFine = wrongParkingFineOverride == null
                ? pricing.fineAmount(ParkingPenalty.Type.WRONG_PARKING) : wrongParkingFineOverride;
        this.wrongParking = new WrongParkingService(incidents, officers, moveGracePeriod, wrongParkingFine);
        this.occupancy = new ZoneOccupancyMonitor(layout);
        for (var session : existingSessions) {
            if (session.status() == ParkingSession.Status.PARKED) trackOccupancy(session);
        }
    }

    /**
     * Reserves a space using the default parking request for an occasional user.
     *
     * @param licensePlate the vehicle's license plate
     * @param at           the timestamp of the event or operation
     * @return the new parking session ID
     */
    public long reserveSpace(String licensePlate, Instant at) {
        return reserveSpace(licensePlate, null, at);
    }

    /**
     * Reserves a space using the default parking request for the supplied account.
     *
     * @param licensePlate the vehicle's license plate
     * @param user         the parking account, or {@code null} for an occasional user
     * @param at           the timestamp of the event or operation
     * @return the new parking session ID
     */
    public long reserveSpace(String licensePlate, ParkingUser user, Instant at) {
        return reserveSpaceForRequest(new ParkingRequest(licensePlate), user, at);
    }

    /**
     * Reserves an eligible space, preferring the shortest walk to the requested hall when supplied.
     *
     * @param request the driver's entry request
     * @param user    the parking account, or {@code null} for an occasional user
     * @param at      the timestamp of the event or operation
     * @return the new parking session ID
     */
    public synchronized long reserveSpaceForRequest(ParkingRequest request, ParkingUser user, Instant at) {
        if (store != null && !store.inTransaction()) {
            return store.transaction(() -> reserveSpaceForRequest(request, user, at));
        }
        Objects.requireNonNull(request, "Parking request is required");
        Objects.requireNonNull(at, "Reservation time is required");
        validateRequest(request, user);

        List<ParkingSession> existingSessions = activeParkingSessions();
        if (hasActiveSession(existingSessions, request.licensePlate())
                || entryQueue.waiting(request.licensePlate())) {
            throw new IllegalStateException("Vehicle already has an active parking session");
        }

        ParkingSpace space = allocation.findAvailableSpace(request, user, existingSessions, at, occupancy.readings());
        if (space == null) {
            throw new IllegalStateException("No available parking space matches the request");
        }
        if (store != null) {
            String gate = layout.gates().keySet().stream().sorted().findFirst().orElseThrow();
            EntryQueueRequest entry = newRequest(request, user, gate, at, dimensions(request.vehicleType()));
            long session = createSession(entry, space, at);
            addEntry(entry.assign(session, at));
            return session;
        }
        return createSession(request, user, space, at);
    }

    /**
     * Records a gate scan and either assigns a space or leaves the request in the shared FIFO admission queue.
     *
     * @param request  the driver's entry request
     * @param user     the parking account, or {@code null} for an occasional user
     * @param gateCode the gate that scanned the vehicle
     * @param at       the scan time
     * @return the request's current waiting or assigned state
     */
    public synchronized EntryQueueRequest requestEntryAtGate(ParkingRequest request, ParkingUser user,
                                                             String gateCode, Instant at) {
        return requestEntryAtGate(request, user, gateCode, at, dimensions(request.vehicleType()));
    }

    public synchronized EntryQueueRequest requestEntryAtGate(ParkingRequest request, ParkingUser user,
                                                             String gateCode, Instant at, double[] dimensions) {
        if (store != null && !store.inTransaction()) {
            return store.transaction(() -> requestEntryAtGate(request, user, gateCode, at, dimensions));
        }
        Objects.requireNonNull(request, "Parking request is required");
        Objects.requireNonNull(gateCode, "Gate code is required");
        Objects.requireNonNull(at, "Entry request time is required");
        requireConfiguredLayout();
        validateRequest(request, user);

        String normalizedGateCode = gateCode.strip().toUpperCase(Locale.ROOT);
        if (!layout.gates().containsKey(normalizedGateCode)) {
            throw new IllegalArgumentException("Unknown gate: " + normalizedGateCode);
        }
        List<ParkingSession> existingSessions = activeParkingSessions();
        if (hasActiveSession(existingSessions, request.licensePlate())
                || entryQueue.waiting(request.licensePlate())) {
            throw new IllegalStateException("Vehicle already has an active parking session or entry request");
        }

        EntryQueueRequest queued = newRequest(request, user, normalizedGateCode, at, dimensions);
        addEntry(queued);
        processWaitingEntryRequests(at);
        return entryQueue.lastRequest();
    }

    /**
     * Lists gate requests in their original cross-gate scan order.
     *
     * @return a snapshot of waiting and assigned gate requests
     */
    public synchronized List<EntryQueueRequest> entryQueueRequests() {
        return entryQueue.requests();
    }

    public synchronized List<EntryQueueRequest> reservedEntryRequests() {
        return entryQueue.reserved();
    }

    private void validateRequest(ParkingRequest request, ParkingUser user) {
        validateDestinationHall(request);
        UserType userType = user == null ? UserType.OCCASIONAL : user.type();
        if (request.needsAccessibleSpace() && !request.hasAccessiblePermit()) {
            throw new IllegalArgumentException("An accessible space requires a verified permit");
        }
        if (userType == UserType.TRANSPORT_OPERATOR && request.intendedStay().compareTo(pricing.includedStayPerVisit()) > 0) {
            throw new IllegalArgumentException("Transport operator stays cannot exceed "
                    + pricing.includedStayPerVisit().toHours() + " hours");
        }
    }

    private boolean hasActiveSession(List<ParkingSession> currentSessions, String plate) {
        if (store != null) return store.activeVisit(plate) != null;
        return currentSessions.stream().anyMatch(session -> session.plate().equals(plate)
                && session.status() != ParkingSession.Status.EXITED);
    }

    private void addEntry(EntryQueueRequest entry) {
        entryQueue.add(entry, !entry.waiting() && requireSession(entry.sessionId()).status() == ParkingSession.Status.RESERVED);
    }

    private long createSession(ParkingRequest request, ParkingUser user, ParkingSpace space, Instant at) {
        long sessionId = sessions.nextId();
        sessions.save(new ParkingSession(sessionId, space.id(), at, user, request));
        return sessionId;
    }

    private EntryQueueRequest newRequest(ParkingRequest request, ParkingUser user, String gate, Instant at,
                                         double[] dimensions) {
        if (store == null) {
            return new EntryQueueRequest(entryQueue.nextRequestId(), request, user, gate, at,
                    EntryQueueRequest.Status.WAITING, null, null);
        }
        ensureManualRun(at);
        ParkingUser account = store.onboard(user, request, dimensions);
        long id = store.addRequest(request, account, gate, at, dimensions);
        if (manualRun) store.manualArrival(at);
        return new EntryQueueRequest(id, request, account, gate, at, EntryQueueRequest.Status.WAITING, null, null);
    }

    private long createSession(EntryQueueRequest entry, ParkingSpace space, Instant at) {
        if (store == null) return createSession(entry.request(), entry.user(), space, at);
        long id = store.addSession(entry.id(), entry.gateCode(), entry.request(), entry.user(), space.id(),
                entry.requestedAt(), at);
        sessions.save(new ParkingSession(id, space.id(), at, entry.user(), entry.request()));
        return id;
    }

    private static double[] dimensions(VehicleType type) {
        return switch (type) {
            case CAR -> new double[]{4.4, 1.8, 1.5};
            case MOTORCYCLE -> new double[]{2.2, 0.8, 1.2};
            case LARGE_VEHICLE -> new double[]{6.2, 2.4, 2.7};
        };
    }

    /**
     * Prevents new admissions from using a parking space after maintenance or a device fault.
     * Existing assignments and actual occupancy remain recorded until their normal events complete.
     *
     * @param spaceId     the parking-space ID
     * @param unavailable whether the space should be disabled for new allocation
     * @param at          the effective time of the change
     */
    public synchronized void setSpaceUnavailable(long spaceId, boolean unavailable, Instant at) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                setSpaceUnavailable(spaceId, unavailable, at);
                return null;
            });
            return;
        }
        Objects.requireNonNull(at, "Change time is required");
        requireSpace(spaceId);
        if (unavailable) {
            unavailableSpaces.add(spaceId);
        } else if (unavailableSpaces.remove(spaceId)) {
            processWaitingEntryRequests(at);
        }
    }

    public synchronized boolean spaceUnavailable(long spaceId) {
        requireSpace(spaceId);
        return unavailableSpaces.contains(spaceId);
    }

    public synchronized Set<Long> unavailableSpaceIds() {
        return Set.copyOf(unavailableSpaces);
    }

    public synchronized void setSpacesUnavailable(List<Long> spaceIds, boolean unavailable, Instant at) {
        if (unavailable) {
            unavailableSpaces.addAll(spaceIds);
        } else {
            for (long space : spaceIds) {
                if (store == null || !store.isClosed(space)) unavailableSpaces.remove(space);
            }
            processWaitingEntryRequests(at);
        }
    }

    public synchronized ParkingSession findActiveSessionByPlate(String plate) {
        String normalizedPlate = Objects.requireNonNull(plate, "License plate is required").strip().toUpperCase(Locale.ROOT);
        if (store != null) {
            var session = store.activeVisit(normalizedPlate);
            if (session != null) return session;
            throw new IllegalArgumentException("No active session for plate: " + plate);
        }
        return sessions.findAll().stream()
                .filter(session -> session.plate().equals(normalizedPlate))
                .filter(session -> session.status() != ParkingSession.Status.EXITED)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("No active session for plate: " + plate));
    }

    private void processWaitingEntryRequests(Instant at) {
        if (layout == null || !entryQueue.hasWaitingRequests()) {
            return;
        }
        List<ParkingSession> currentSessions = new ArrayList<>(activeParkingSessions());
        var available = allocation.availability(currentSessions, occupancy.readings());
        Set<ParkingAllocation.Requirements> unavailableRequestTypes = new HashSet<>();
        entryQueue.assignWaiting(at, entry -> {
            ParkingRequest request = entry.request();
            var requirements = ParkingAllocation.Requirements.from(request, entry.user());
            if (unavailableRequestTypes.contains(requirements)) return null;
            ParkingSpace space = allocation.findAvailableSpace(request, requirements, currentSessions, at, available);
            if (space == null) {
                // Only reservations are added during this pass, so no matching space can become available.
                unavailableRequestTypes.add(requirements);
                return null;
            }
            long sessionId = createSession(entry, space, at);
            currentSessions.add(sessions.findById(sessionId).orElseThrow());
            available.reserve(space);
            return sessionId;
        });
    }

    /**
     * Checks that a supplied destination can be resolved by the configured layout.
     *
     * @param request the entry request to validate
     */
    private void validateDestinationHall(ParkingRequest request) {
        String hallCode = request.destinationHallCode();
        if (hallCode == null) {
            return;
        }
        if (layout == null) {
            throw new IllegalStateException("Destination hall allocation requires a configured parking layout");
        }
        if (!layout.hallCodes().contains(hallCode)) {
            throw new IllegalArgumentException("Unknown destination hall: " + hallCode);
        }
    }

    /**
     * Reports actual occupancy for every configured zone.
     *
     * @return zone occupancy snapshots in layout order
     */
    public synchronized List<ZoneOccupancy> zoneOccupancy() {
        requireConfiguredLayout();
        requireConfiguredLayout();
        return List.copyOf(occupancy.readings().values());
    }

    /**
     * Lists current and resolved 80 percent zone warning periods.
     *
     * @return a snapshot of zone warning history
     */
    public synchronized List<ZoneOccupancyAlert> zoneOccupancyAlerts() {
        return occupancy.warnings();
    }

    private void recordZoneAlert(ZoneOccupancyAlert alert, int threshold) {
        if (threshold == 80) updatePatrolAlert(PatrolAlert.Key.occupancy(alert), alert.resolvedAt());
        if (store != null) store.zoneAlert(alert, threshold);
    }

    public synchronized List<PatrolAlert> patrolAlerts() {
        return List.copyOf(patrolAlerts.values());
    }

    public List<PatrolOfficer> patrolOfficers() {
        return officers;
    }

    /**
     * Records one officer report for a notification, including notifications whose underlying condition already cleared.
     *
     * @param key the identity of the alert being reported
     * @param officerId the identifier of the patrol officer
     * @param notes the observations or actions included in the report
     * @param at the time the officer report was submitted
     */
    public synchronized void reportPatrolFollowUp(PatrolAlert.Key key, long officerId, String notes, Instant at) {
        var alert = patrolAlerts.get(key);
        if (alert == null || alert.report() != null || at.isBefore(key.notifiedAt())) {
            throw new IllegalArgumentException("The patrol notification is no longer available for a report");
        }
        requirePatrolOfficer(officerId);
        String reportNotes = notes.strip();
        if (reportNotes.codePointCount(0, reportNotes.length()) > 1000) {
            throw new IllegalArgumentException("Patrol notes must have at most 1000 characters");
        }
        var report = new PatrolAlert.Report(officerId, reportNotes, at);
        if (store != null) store.patrolAlertReport(key, report);
        patrolAlerts.put(key, alert.withReport(report));
    }

    public record AccessibleSpaceCheck(long sessionId, long spaceId, Instant parkedAt, String plate,
                                       boolean hasPermit, ParkingPenalty penalty) {}

    /**
     * Lists the vehicles currently occupying accessible spaces together with their permit and penalty status.
     *
     * @return the current accessible-space occupancies and permit checks
     */
    public synchronized List<AccessibleSpaceCheck> accessibleSpaceChecks() {
        return activeParkingSessions().stream().filter(visit -> visit.status() == ParkingSession.Status.PARKED)
                .filter(visit -> spacesById.get(visit.lastOccupancy().spaceId()).accessible())
                .map(visit -> new AccessibleSpaceCheck(visit.id(), visit.lastOccupancy().spaceId(),
                        visit.lastOccupancy().parkedAt(), visit.plate(), visit.request().hasAccessiblePermit(),
                        visit.lastOccupancy().accessibleSpacePenalty())).toList();
    }

    /**
     * Checks that the observed vehicle still occupies the selected space before confirming a permit violation.
     *
     * @param check the current accessible-space observation to verify
     * @param officerId the identifier of the patrol officer
     * @param at the time of the officer's confirmation
     */
    public synchronized void verifyAccessibleSpace(AccessibleSpaceCheck check, long officerId, Instant at) {
        var session = requireSession(check.sessionId());
        if (!session.occupiesSpace(check.spaceId()) || !session.lastOccupancy().parkedAt().equals(check.parkedAt())) {
            throw new IllegalArgumentException("The vehicle no longer occupies the selected space");
        }
        confirmAccessibleSpaceViolation(check.sessionId(), check.spaceId(), officerId, at);
    }

    /**
     * Returns current and resolved 90 percent allocation pauses in detection order.
     *
     * @return the current and resolved allocation pauses in detection order
     */
    public synchronized List<ZoneOccupancyAlert> zoneAllocationPauses() {
        return occupancy.allocationPauses();
    }

    /**
     * Finds a parking session by its identifier for application-layer response mapping.
     *
     * @param sessionId the parking session ID
     * @return the stored session
     */
    public synchronized ParkingSession findSession(long sessionId) {
        return requireSession(sessionId);
    }

    /**
     * Lists current and completed parking sessions for application-layer response mapping.
     *
     * @return a snapshot of stored sessions
     */
    public synchronized List<ParkingSession> parkingSessions() {
        return sessions.findAll();
    }

    public synchronized List<ParkingSession> activeParkingSessions() {
        return store == null ? sessions.findAll().stream()
                .filter(visit -> visit.status() != ParkingSession.Status.EXITED).toList()
                : store.activeVisits();
    }

    /**
     * Returns the configured inventory used by allocation and device simulation.
     *
     * @return the parking layout
     * @throws IllegalStateException if this service was constructed with standalone spaces
     */
    public ParkingLayout parkingLayout() {
        requireConfiguredLayout();
        return layout;
    }

    private record OverstayCheck(ParkingSession session, SpaceOccupancy occupancy, Instant limit) {}

    private void trackOccupancy(ParkingSession session) {
        var occupancy = session.lastOccupancy();
        this.occupancy.change(occupancy.spaceId(), 1);
        if (!occupancy.correctlyParked()) wronglyParked.put(session.id(), session);
        if (session.overstayPenalty() == null) {
            Instant parkedAt = occupancy.parkedAt();
            Instant limit = parkedAt.plus(session.request().intendedStay().minus(session.occupiedDurationThrough(parkedAt)));
            overstayChecks.add(new OverstayCheck(session, occupancy, limit));
        }
    }

    private void requireConfiguredLayout() {
        if (layout == null) {
            throw new IllegalStateException("Zone occupancy requires a configured parking layout");
        }
    }

    /**
     * Records the vehicle crossing the entrance barrier.
     *
     * @param sessionId the parking session ID
     * @param at        the timestamp of the event or operation
     */
    public synchronized void confirmEntry(long sessionId, Instant at) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                confirmEntry(sessionId, at);
                return null;
            });
            return;
        }
        ParkingSession session = requireSession(sessionId);
        session.confirmEntry(at);
        sessions.save(session);
        entryQueue.entered(sessionId);
        if (session.userType() == UserType.TRANSPORT_OPERATOR) {
            var pass = billing.activatePass(session, at);
            if (store != null) store.pass(pass);
        }
    }

    /**
     * Records actual occupancy and updates any wrong-parking incident for the vehicle.
     *
     * @param sessionId       the parking session ID
     * @param observedSpaceId the space reported by the parking device
     * @param at              the timestamp of the event or operation
     */
    public synchronized void confirmParking(long sessionId, long observedSpaceId, Instant at) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                confirmParking(sessionId, observedSpaceId, at);
                return null;
            });
            return;
        }
        ParkingSession session = requireSession(sessionId);
        requireSpace(observedSpaceId);
        boolean assignedToAnother = false;
        boolean assignedSpaceTaken = false;
        for (var other : activeParkingSessions()) {
            if (other.id() == sessionId) continue;
            if (other.occupiesSpace(observedSpaceId)) {
                throw new IllegalStateException("Space already has a confirmed occupant");
            }
            assignedToAnother |= reservesSpace(other, observedSpaceId);
            if (observedSpaceId != session.spaceId()) {
                assignedSpaceTaken |= reservesSpace(other, session.spaceId()) || other.occupiesSpace(session.spaceId());
            }
        }
        boolean correctlyParked = observedSpaceId == session.spaceId() && !assignedToAnother;
        session.confirmParking(observedSpaceId, at, correctlyParked);
        trackOccupancy(session);
        if (correctlyParked) {
            wrongParking.close(sessionId, true, at);
        } else {
            // If the vehicle parks incorrectly again, its original space may already be reserved for another vehicle.
            if (!(observedSpaceId == session.spaceId() ? assignedToAnother : assignedSpaceTaken)) {
                session.retainAssignedSpace();
            }
            wrongParking.observeWrongParking(session, observedSpaceId, at);
        }
        sessions.save(session);
        occupancy.updateAlerts(at, this::recordZoneAlert);
    }

    /**
     * Ends the session's current occupancy and checks any move deadline.
     *
     * @param sessionId the parking session ID
     * @param at        the timestamp of the event or operation
     */
    public synchronized void confirmSpaceDeparture(long sessionId, Instant at) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                confirmSpaceDeparture(sessionId, at);
                return null;
            });
            return;
        }
        confirmSpaceDeparture(requireSession(sessionId), at);
    }

    /**
     * Ends occupancy after verifying the reported space matches the current one.
     *
     * @param sessionId       the parking session ID
     * @param observedSpaceId the space reported by the parking device
     * @param at              the timestamp of the event or operation
     */
    public synchronized void confirmSpaceDeparture(long sessionId, long observedSpaceId, Instant at) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                confirmSpaceDeparture(sessionId, observedSpaceId, at);
                return null;
            });
            return;
        }
        ParkingSession session = requireSession(sessionId);
        if (!session.occupiesSpace(observedSpaceId)) {
            throw new IllegalStateException("Departure does not match the current occupied space");
        }
        confirmSpaceDeparture(session, at);
    }

    /**
     * Ends the occupancy, checks its move deadline if needed, and saves the session.
     *
     * @param session the parking session
     * @param at      the timestamp of the event or operation
     */
    private void confirmSpaceDeparture(ParkingSession session, Instant at) {
        session.confirmSpaceDeparture(at);
        occupancy.change(session.lastOccupancy().spaceId(), -1);
        wronglyParked.remove(session.id());
        if (!session.lastOccupancy().correctlyParked()) {
            wrongParking.checkDeadline(session.id(), at);
        }
        assessOverstay(session, at);
        resolveOverstay(session.id(), at);
        sessions.save(session);
        occupancy.updateAlerts(at, this::recordZoneAlert);
        processWaitingEntryRequests(at);
    }

    /**
     * Records arrival at the exit and evaluates any unresolved wrong parking.
     *
     * @param sessionId the parking session ID
     * @param at        the timestamp of the event or operation
     */
    public synchronized void confirmExitArrival(long sessionId, Instant at) {
        confirmExitArrival(sessionId, null, at);
    }

    public synchronized void confirmExitArrival(long sessionId, String exitGateCode, Instant at) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                confirmExitArrival(sessionId, exitGateCode, at);
                return null;
            });
            return;
        }
        ParkingSession session = requireSession(sessionId);
        session.confirmExitArrival(at, exitGateCode);
        wrongParking.onExitArrival(sessionId, at);
        assessOverstay(session, at);
        sessions.save(session);
    }

    /**
     * Records payment after checking for pending occupancy reviews.
     *
     * @param sessionId the parking session ID
     * @param at        the timestamp of the event or operation
     */
    public synchronized void confirmPayment(long sessionId, Instant at) {
        confirmPayment(sessionId, at, null);
    }

    public synchronized void confirmPayment(long sessionId, Instant at, String paymentMethod) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                confirmPayment(sessionId, at, paymentMethod);
                return null;
            });
            return;
        }
        ParkingSession session = requireSession(sessionId);
        if (wrongParking.needsReview(sessionId)) {
            throw new IllegalStateException("Wrong parking requires review before settlement");
        }
        if (session.status() == ParkingSession.Status.LEFT_SPACE) {
            confirmExitArrival(sessionId, at);
        }
        if (session.status() != ParkingSession.Status.AT_EXIT) {
            throw new IllegalStateException("Expected AT_EXIT but session is " + session.status());
        }
        session.confirmSettlement(calculateExitCharge(session), at, paymentMethod);
        sessions.save(session);
    }

    /**
     * Records the vehicle crossing the exit barrier.
     *
     * @param sessionId the parking session ID
     * @param at        the timestamp of the event or operation
     */
    public synchronized void confirmExit(long sessionId, Instant at) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                confirmExit(sessionId, at);
                return null;
            });
            return;
        }
        ParkingSession session = requireSession(sessionId);
        billing.checkExitMonth(session, at);
        boolean releasesSpace = session.holdsSpace();
        session.confirmExit(at);
        sessions.save(session);
        billing.recordExit(session);
        if (store != null && session.settledCharge() != null
                && session.settledCharge().monthlyParkingFee().signum() > 0) {
            store.bill(billing.monthlyBill(session.userId(), YearMonth.from(at.atZone(store.timeZone()))));
        }
        if (releasesSpace) {
            processWaitingEntryRequests(at);
        }
        if (store != null && manualRun) store.manualProgress(at);
    }

    /**
     * Shows the amounts due at the exit or returns the previously settled charge.
     *
     * @param sessionId the parking session ID
     * @return the itemized charge
     */
    public synchronized ParkingCharge exitCharge(long sessionId) {
        ParkingSession session = requireSession(sessionId);
        if (session.settledCharge() != null) {
            return session.settledCharge();
        }
        if (session.status() != ParkingSession.Status.AT_EXIT) {
            throw new IllegalStateException("The vehicle has not reached the exit");
        }
        if (wrongParking.needsReview(sessionId)) {
            throw new IllegalStateException("Wrong parking requires review before settlement");
        }
        return calculateExitCharge(session);
    }

    private ParkingCharge calculateExitCharge(ParkingSession session) {
        return pricingService.calculate(session.billableDuration(), session.userType(), penalties(session));
    }

    public synchronized MonthlyParkingBill monthlyBill(long userId, YearMonth month) {
        return billing.monthlyBill(userId, month);
    }

    public synchronized MonthlyParkingBill debitMonthlyBill(long userId, YearMonth month, Instant at) {
        if (store != null && !store.inTransaction()) {
            return store.transaction(() -> debitMonthlyBill(userId, month, at));
        }
        var bill = billing.debitMonthlyBill(userId, month, at);
        if (store != null) store.bill(bill);
        return bill;
    }

    public synchronized List<TransportPassPayment> transportPassPayments() {
        return billing.transportPassPayments();
    }

    /**
     * Records a patrol officer's verification of unauthorized use of the currently occupied accessible space.
     *
     * @param sessionId the offending visit
     * @param spaceId   the observed space
     * @param officerId the verifying patrol officer
     * @param at        the verification time
     * @return the fine for this occupancy, including on repeated reports
     */
    public synchronized ParkingPenalty confirmAccessibleSpaceViolation(long sessionId, long spaceId,
                                                                       long officerId, Instant at) {
        if (store != null && !store.inTransaction()) {
            return store.transaction(() -> confirmAccessibleSpaceViolation(sessionId, spaceId, officerId, at));
        }
        Objects.requireNonNull(at, "Verification time is required");
        ParkingSession session = requireSession(sessionId);
        requirePatrolOfficer(officerId);
        if (!session.occupiesSpace(spaceId) || at.isBefore(session.lastOccupancy().parkedAt())) {
            throw new IllegalArgumentException("Report does not match a current occupancy at the verification time");
        }
        boolean accessibleSpace = spacesById.get(spaceId).accessible();
        if (!accessibleSpace || session.request().hasAccessiblePermit()) {
            throw new IllegalArgumentException("Occupancy is not an unauthorized use of an accessible space");
        }
        var existing = session.lastOccupancy().accessibleSpacePenalty();
        if (existing != null) return existing;
        ParkingPenalty.Type type = ParkingPenalty.Type.UNAUTHORIZED_ACCESSIBLE_SPACE_USE;
        ParkingPenalty penalty = session.recordAccessibleSpaceViolation(
                new ParkingPenalty(type, pricing.fineAmount(type), at, spaceId, officerId));
        sessions.save(session);
        return penalty;
    }

    private void requirePatrolOfficer(long officerId) {
        if (officers.stream().noneMatch(officer -> officer.id() == officerId)) {
            throw new IllegalArgumentException("Unknown patrol officer: " + officerId);
        }
    }

    /**
     * Checks parked vehicles against their declared parking durations at the supplied simulation time.
     *
     * @param at the current simulation time
     */
    public synchronized void checkParkingOverstays(Instant at) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                checkParkingOverstays(at);
                return null;
            });
            return;
        }
        Objects.requireNonNull(at, "Check time is required");
        while (!overstayChecks.isEmpty() && overstayChecks.element().limit.isBefore(at)) {
            var check = overstayChecks.remove();
            if (check.session.status() == ParkingSession.Status.PARKED && check.session.lastOccupancy() == check.occupancy
                    && assessOverstay(check.session, at)) {
                sessions.save(check.session);
            }
        }
    }

    private boolean assessOverstay(ParkingSession session, Instant at) {
        if (session.overstayPenalty() != null || at.isBefore(session.lastOccupancy().parkedAt())
                || session.occupiedDurationThrough(at).compareTo(session.request().intendedStay()) <= 0) {
            return false;
        }
        ParkingPenalty.Type type = ParkingPenalty.Type.DECLARED_STAY_OVERRUN;
        session.recordOverstayPenalty(new ParkingPenalty(type, pricing.fineAmount(type),
                at, session.lastOccupancy().spaceId(), null));
        var key = new PatrolAlert.Key(PatrolAlert.Type.PARKING_OVERSTAY, null,
                session.overstayPenalty().spaceId(), session.id(), at);
        updatePatrolAlert(key, null);
        activeOverstays.put(session.id(), key);
        if (store != null) store.overstay(session.id(), session.overstayPenalty());
        if (session.status() != ParkingSession.Status.PARKED) resolveOverstay(session.id(), at);
        return true;
    }

    private void resolveOverstay(long sessionId, Instant at) {
        var key = activeOverstays.remove(sessionId);
        if (key == null) return;
        updatePatrolAlert(key, at);
        if (store != null) store.resolveOverstay(sessionId, at);
    }

    public synchronized List<ParkingPenalty> parkingPenalties(long sessionId) {
        return penalties(requireSession(sessionId));
    }

    private List<ParkingPenalty> penalties(ParkingSession session) {
        List<ParkingPenalty> result = new ArrayList<>();
        for (var fine : wrongParking.fines(session.id())) {
            result.add(new ParkingPenalty(ParkingPenalty.Type.WRONG_PARKING, fine.amount(), fine.issuedAt(), null, null));
        }
        for (SpaceOccupancy occupancy : session.occupancies()) {
            if (occupancy.accessibleSpacePenalty() != null) {
                result.add(occupancy.accessibleSpacePenalty());
            }
        }
        if (session.overstayPenalty() != null) {
            result.add(session.overstayPenalty());
        }
        result.sort(Comparator.comparing(ParkingPenalty::issuedAt));
        return List.copyOf(result);
    }

    /**
     * Lists incidents recorded by the parking service.
     *
     * @return the recorded security incidents
     */
    public synchronized List<SecurityIncident> securityIncidents() {
        return wrongParking.allIncidents();
    }

    /**
     * Totals the fines recorded for one parking session.
     *
     * @param sessionId the parking session ID
     * @return the total wrong-parking fine, or zero when none was issued
     */
    public synchronized BigDecimal wrongParkingFineTotal(long sessionId) {
        requireSession(sessionId);
        return wrongParking.fineTotal(sessionId);
    }

    /**
     * Records a patrol update and starts the move deadline when the driver is notified.
     *
     * @param incidentId the security incident ID
     * @param message    the patrol report
     */
    public synchronized void reportPatrolMessage(long incidentId, PatrolMessage message) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                reportPatrolMessage(incidentId, message);
                return null;
            });
            return;
        }
        wrongParking.report(incidentId, message);
    }

    /**
     * Checks vehicles still occupying wrong spaces after device events have been processed through the given time.
     *
     * @param at the timestamp of the event or operation
     */
    public synchronized void checkMoveDeadlines(Instant at) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                checkMoveDeadlines(at);
                return null;
            });
            return;
        }
        for (ParkingSession session : wronglyParked.values()) {
            if (!session.lastOccupancy().parkedAt().isAfter(at)) {
                wrongParking.checkDeadline(session.id(), at);
            }
        }
    }

    /**
     * Flags a wrong-parking incident for manual review.
     *
     * @param incidentId the security incident ID
     */
    public synchronized void reportOccupancyUncertain(long incidentId) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                reportOccupancyUncertain(incidentId);
                return null;
            });
            return;
        }
        wrongParking.requestReview(incidentId);
    }

    /**
     * Applies the review decision and updates the incident's fine.
     *
     * @param incidentId the security incident ID
     * @param upholdFine whether the review confirms that a fine is due
     * @param at         the timestamp of the event or operation
     */
    public synchronized void completeOccupancyReview(long incidentId, boolean upholdFine, Instant at) {
        if (store != null && !store.inTransaction()) {
            store.transaction(() -> {
                completeOccupancyReview(incidentId, upholdFine, at);
                return null;
            });
            return;
        }
        wrongParking.completeReview(incidentId, upholdFine, at);
    }

    /**
     * Checks whether a session still holds its assigned space.
     *
     * @param session the parking session
     * @param spaceId the parking space ID
     * @return whether the space is reserved by the session
     */
    private boolean reservesSpace(ParkingSession session, long spaceId) {
        return session.spaceId() == spaceId && session.holdsSpace();
    }

    /**
     * Looks up an existing session for a parking operation.
     *
     * @param sessionId the parking session ID
     * @return the stored parking session
     */
    private ParkingSession requireSession(long sessionId) {
        return sessions.findById(sessionId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown parking session: " + sessionId));
    }

    private void requireSpace(long spaceId) {
        if (!spacesById.containsKey(spaceId)) {
            throw new IllegalArgumentException("Unknown parking space: " + spaceId);
        }
    }
}
