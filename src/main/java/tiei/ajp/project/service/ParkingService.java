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
import tiei.ajp.project.model.PatrolMessage;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.SpaceOccupancy;
import tiei.ajp.project.model.TransportPassPayment;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.model.ZoneOccupancy;
import tiei.ajp.project.model.ZoneOccupancyAlert;
import tiei.ajp.project.repository.ParkingSessionRepository;
import tiei.ajp.project.repository.ParkingDatabase;
import tiei.ajp.project.device.DeviceAlert;
import tiei.ajp.project.repository.SecurityIncidentRepository;
import tiei.ajp.project.utils.ParkingPricingLoader;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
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
    private static final Duration LONG_STAY_THRESHOLD = Duration.ofDays(3);

    private final ParkingLayout layout;
    private final Map<String, Integer> zoneCapacities;
    private final List<ParkingSpace> spaces;
    private final Map<Long, ParkingSpace> spacesById;
    private final Map<AllocationOrder, List<RankedSpace>> rankedSpaces = new HashMap<>();
    private final Map<String, Integer> occupiedByZone = new HashMap<>();
    private final Map<Long, ParkingSession> wronglyParked = new LinkedHashMap<>();
    private final PriorityQueue<OverstayCheck> overstayChecks =
            new PriorityQueue<>(Comparator.comparing(OverstayCheck::limit).thenComparingLong(check -> check.session.id()));
    private final ParkingSessionRepository sessions;
    private final WrongParkingService wrongParking;
    private final List<PatrolOfficer> officers;
    private final ParkingPricing pricing;
    private final ParkingPricingService pricingService;
    private final ParkingBillingService billing;
    private final List<ZoneOccupancyAlert> zoneAlerts = new ArrayList<>();
    private final Map<String, Integer> activeZoneAlerts = new HashMap<>();
    private final List<ZoneOccupancyAlert> zoneAllocationPauses = new ArrayList<>();
    private final Map<String, Integer> activeZoneAllocationPauses = new HashMap<>();
    private final List<EntryQueueRequest> entryQueueRequests = new ArrayList<>();
    private final Set<Long> unavailableSpaces = new HashSet<>();
    private final Set<String> waitingPlates = new HashSet<>();
    private final Map<Long, Integer> waitingEntries = new LinkedHashMap<>();
    private final Map<Long, EntryQueueRequest> reservedEntries = new HashMap<>();
    private long nextEntryRequestId = 1;
    private ParkingDatabase database;
    private boolean automaticRun;

    public ParkingService(ParkingDatabase database) throws java.io.IOException {
        this(database.layout(), database.layout().spaces(), database.sessions(), database.incidents(),
                database.officers(), Duration.ofMinutes(3), database.pricing(), null, database.timeZone());
        this.database = database;
        unavailableSpaces.addAll(database.closedSpaces());
    }

    public ParkingDatabase database() {
        return database;
    }

    public synchronized void beginAutomaticRun(Instant at, int scale, int count, long seed, String config) {
        if (database == null) return;
        if (manualRun) database.finishManualRun();
        database.begin("Automatic traffic", at, scale, count, seed, config);
        automaticRun = true;
        manualRun = false;
        entryQueueRequests.clear();
        waitingPlates.clear();
        waitingEntries.clear();
        reservedEntries.clear();
        clearOccupancy();
        billing.clearVisits();
        billing.restore(List.of(), List.of());
        activeZoneAlerts.clear();
        activeZoneAllocationPauses.clear();
        zoneAlerts.clear();
        zoneAllocationPauses.clear();
        unavailableSpaces.clear();
        unavailableSpaces.addAll(database.closedSpaces());
    }

    public void resumeAutomaticRun() {
        automaticRun = true;
        manualRun = false;
    }

    public synchronized void finishAutomaticRun(boolean complete) {
        if (complete) automaticRun = false;
    }

    public void restoreDatabaseState(List<ParkingDatabase.SpaceState> states) {
        manualRun = true;
        for (var entry : database.restoreRequests()) addEntry(entry);
        billing.restore(database.restoreBills(), database.restorePasses());
        for (var alert : database.restoreZoneAlerts(80)) {
            if (alert.active()) activeZoneAlerts.put(alert.zoneCode(), zoneAlerts.size());
            zoneAlerts.add(alert);
        }
        for (var alert : database.restoreZoneAlerts(90)) {
            if (alert.active()) activeZoneAllocationPauses.put(alert.zoneCode(), zoneAllocationPauses.size());
            zoneAllocationPauses.add(alert);
        }
        for (var state : states) {
            if (state.manual() || state.camera() || state.sensor()) unavailableSpaces.add(state.space());
        }
    }

    public void recordDeviceAlert(DeviceAlert alert) {
        if (database != null) database.deviceAlert(alert);
    }

    public void recordSpaceState(long space, boolean manual, boolean camera, boolean sensor, Instant at) {
        if (database != null) {
            ensureManualRun(at);
            database.spaceState(space, manual, camera, sensor, at);
        }
    }

    private boolean manualRun;

    private void clearOccupancy() {
        occupiedByZone.clear();
        wronglyParked.clear();
        overstayChecks.clear();
    }

    private synchronized void ensureManualRun(Instant at) {
        if (database.runId() == 0 || !automaticRun && !manualRun) {
            if (database.runId() != 0) {
                entryQueueRequests.clear();
                waitingPlates.clear();
                waitingEntries.clear();
                reservedEntries.clear();
                clearOccupancy();
                billing.clearVisits();
                billing.restore(List.of(), List.of());
                activeZoneAlerts.clear();
                activeZoneAllocationPauses.clear();
                zoneAlerts.clear();
                zoneAllocationPauses.clear();
            }
            database.begin("Manual parking", at, 1, 0, 0, "{}");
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
        this.sessions = sessions;
        this.officers = List.copyOf(officers);
        this.pricing = Objects.requireNonNull(pricing, "Pricing is required");
        this.pricingService = new ParkingPricingService(pricing);
        var existingSessions = sessions.findAll();
        this.billing = new ParkingBillingService(pricing, existingSessions, billingZone);
        BigDecimal wrongParkingFine = wrongParkingFineOverride == null
                ? pricing.fineAmount(ParkingPenalty.Type.WRONG_PARKING) : wrongParkingFineOverride;
        this.wrongParking = new WrongParkingService(incidents, officers, moveGracePeriod, wrongParkingFine);
        this.zoneCapacities = configuredZoneCapacities(layout);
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
        if (database != null && !database.inTransaction()) {
            return database.transaction(() -> reserveSpaceForRequest(request, user, at));
        }
        Objects.requireNonNull(request, "Parking request is required");
        Objects.requireNonNull(at, "Reservation time is required");
        validateRequest(request, user);

        List<ParkingSession> existingSessions = activeParkingSessions();
        if (hasActiveSession(existingSessions, request.licensePlate())
                || hasWaitingEntryRequest(request.licensePlate())) {
            throw new IllegalStateException("Vehicle already has an active parking session");
        }

        ParkingSpace space = findAvailableSpace(request, user, existingSessions, at);
        if (space == null) {
            throw new IllegalStateException("No available parking space matches the request");
        }
        if (database != null) {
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
        if (database != null && !database.inTransaction()) {
            return database.transaction(() -> requestEntryAtGate(request, user, gateCode, at, dimensions));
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
                || hasWaitingEntryRequest(request.licensePlate())) {
            throw new IllegalStateException("Vehicle already has an active parking session or entry request");
        }

        EntryQueueRequest queued = newRequest(request, user, normalizedGateCode, at, dimensions);
        addEntry(queued);
        processWaitingEntryRequests(at);
        return entryQueueRequests.get(entryQueueRequests.size() - 1);
    }

    /**
     * Lists gate requests in their original cross-gate scan order.
     *
     * @return a snapshot of waiting and assigned gate requests
     */
    public synchronized List<EntryQueueRequest> entryQueueRequests() {
        return List.copyOf(entryQueueRequests);
    }

    public synchronized List<EntryQueueRequest> reservedEntryRequests() {
        if (reservedEntries.size() <= 1) return List.copyOf(reservedEntries.values());
        return reservedEntries.values().stream().sorted(Comparator.comparingLong(EntryQueueRequest::id)).toList();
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
        if (database != null) return database.activeVisit(plate) != null;
        return currentSessions.stream().anyMatch(session -> session.plate().equals(plate)
                && session.status() != ParkingSession.Status.EXITED);
    }

    private boolean hasWaitingEntryRequest(String plate) {
        return waitingPlates.contains(plate);
    }

    private void addEntry(EntryQueueRequest entry) {
        if (entry.waiting()) {
            waitingPlates.add(entry.request().licensePlate());
            waitingEntries.put(entry.id(), entryQueueRequests.size());
        } else if (requireSession(entry.sessionId()).status() == ParkingSession.Status.RESERVED) {
            reservedEntries.put(entry.sessionId(), entry);
        }
        entryQueueRequests.add(entry);
    }

    private record Requirements(UserType userType, VehicleType vehicleType, boolean charging,
                                boolean accessible, boolean longStay) {
        static Requirements from(ParkingRequest request, ParkingUser user) {
            return new Requirements(user == null ? UserType.OCCASIONAL : user.type(), request.vehicleType(),
                    request.needsCharging(), request.needsAccessibleSpace(),
                    request.intendedStay().compareTo(LONG_STAY_THRESHOLD) > 0);
        }
    }

    private record AllocationOrder(Requirements requirements, String hall, boolean farther) {}

    private record RankedSpace(ParkingSpace space, double distance) {}

    private record Availability(Map<String, ZoneOccupancy> occupancy, Set<Long> taken) {}

    private ParkingSpace findAvailableSpace(ParkingRequest request, ParkingUser user,
                                            List<ParkingSession> existingSessions, Instant at) {
        return findAvailableSpace(request, Requirements.from(request, user), existingSessions, at,
                availability(existingSessions));
    }

    private Availability availability(List<ParkingSession> existingSessions) {
        Set<Long> taken = new HashSet<>();
        for (ParkingSession session : existingSessions) {
            if (session.holdsSpace()) taken.add(session.spaceId());
            if (session.status() == ParkingSession.Status.PARKED) taken.add(session.lastOccupancy().spaceId());
        }
        return new Availability(layout == null ? Map.of() : occupancyByZone(), taken);
    }

    private List<RankedSpace> rankSpaces(AllocationOrder order) {
        var matching = new ArrayList<RankedSpace>();
        for (ParkingSpace space : spaces) {
            if (matchesRequest(space, order.requirements)) {
                double distance = order.hall == null ? 0 : layout.walkingDistanceToHallMeters(space.id(), order.hall);
                matching.add(new RankedSpace(space, distance));
            }
        }
        Comparator<RankedSpace> distance = Comparator.comparingDouble(RankedSpace::distance);
        if (order.hall != null) matching.sort(order.farther ? distance.reversed() : distance);
        return matching;
    }

    private ParkingSpace findAvailableSpace(ParkingRequest request, Requirements requirements,
                                            List<ParkingSession> existingSessions, Instant at, Availability available) {
        String hall = request.destinationHallCode();
        boolean farther = request.prefersFartherSpace(at);
        var order = new AllocationOrder(requirements, hall, farther);
        var candidates = rankedSpaces.computeIfAbsent(order, this::rankSpaces);
        ParkingSpace best = null;
        double distanceLimit = 0;
        long bestLoad = Long.MAX_VALUE;
        Map<Long, Long> aisleLoads = Map.of();
        for (var candidate : candidates) {
            if (best != null && candidate.distance > distanceLimit) break;
            var space = candidate.space;
            if (available.taken.contains(space.id()) || unavailableSpaces.contains(space.id())
                    || !acceptsNewAssignment(space, available.occupancy)) continue;
            if (best == null) {
                if (hall == null || farther || existingSessions.stream().noneMatch(s -> s.reservedAt().equals(at))) {
                    return space;
                }
                distanceLimit = candidate.distance + 25;
                aisleLoads = aisleLoads(existingSessions);
            }
            long load = aisleLoads.getOrDefault(space.aisleId(), 0L);
            if (load < bestLoad) {
                best = space;
                bestLoad = load;
            }
        }
        return best;
    }

    private Map<Long, Long> aisleLoads(List<ParkingSession> sessions) {
        Map<Long, Long> loads = new HashMap<>();
        for (ParkingSession session : sessions) {
            Long assignedAisleId = null;
            if (session.holdsSpace()) {
                ParkingSpace assigned = spacesById.get(session.spaceId());
                if (assigned != null) {
                    assignedAisleId = assigned.aisleId();
                    loads.merge(assignedAisleId, 1L, Long::sum);
                }
            }
            if (session.status() == ParkingSession.Status.PARKED) {
                ParkingSpace occupied = spacesById.get(session.lastOccupancy().spaceId());
                if (occupied != null && !Objects.equals(assignedAisleId, occupied.aisleId())) {
                    loads.merge(occupied.aisleId(), 1L, Long::sum);
                }
            }
        }
        return loads;
    }

    private long createSession(ParkingRequest request, ParkingUser user, ParkingSpace space, Instant at) {
        long sessionId = sessions.nextId();
        sessions.save(new ParkingSession(sessionId, space.id(), at, user, request));
        return sessionId;
    }

    private EntryQueueRequest newRequest(ParkingRequest request, ParkingUser user, String gate, Instant at,
                                         double[] dimensions) {
        if (database == null) {
            return new EntryQueueRequest(nextEntryRequestId++, request, user, gate, at,
                    EntryQueueRequest.Status.WAITING, null, null);
        }
        ensureManualRun(at);
        ParkingUser account = database.onboard(user, request, dimensions);
        long id = database.addRequest(request, account, gate, at, dimensions);
        if (manualRun) database.manualArrival(at);
        return new EntryQueueRequest(id, request, account, gate, at, EntryQueueRequest.Status.WAITING, null, null);
    }

    private long createSession(EntryQueueRequest entry, ParkingSpace space, Instant at) {
        if (database == null) return createSession(entry.request(), entry.user(), space, at);
        long id = database.addSession(entry.id(), entry.gateCode(), entry.request(), entry.user(), space.id(),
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
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
                if (database == null || !database.isClosed(space)) unavailableSpaces.remove(space);
            }
            processWaitingEntryRequests(at);
        }
    }

    public synchronized ParkingSession findActiveSessionByPlate(String plate) {
        String normalizedPlate = Objects.requireNonNull(plate, "License plate is required").strip().toUpperCase(Locale.ROOT);
        if (database != null) {
            var session = database.activeVisit(normalizedPlate);
            if (session != null) return session;
            throw new IllegalArgumentException("No active session for plate: " + plate);
        }
        return sessions.findAll().stream()
                .filter(session -> session.plate().equals(normalizedPlate))
                .filter(session -> session.status() != ParkingSession.Status.EXITED)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("No active session for plate: " + plate));
    }

    private void processWaitingEntryRequests(Instant at) {
        if (layout == null || waitingEntries.isEmpty()) {
            return;
        }
        List<ParkingSession> currentSessions = new ArrayList<>(activeParkingSessions());
        var available = availability(currentSessions);
        Set<Requirements> unavailableRequestTypes = new HashSet<>();
        var iterator = waitingEntries.values().iterator();
        while (iterator.hasNext()) {
            int index = iterator.next();
            EntryQueueRequest entry = entryQueueRequests.get(index);
            if (entry.requestedAt().isAfter(at)) {
                continue;
            }
            ParkingRequest request = entry.request();
            var requirements = Requirements.from(request, entry.user());
            if (unavailableRequestTypes.contains(requirements)) {
                continue;
            }
            ParkingSpace space = findAvailableSpace(request, requirements, currentSessions, at, available);
            if (space == null) {
                // Only reservations are added during this pass, so no matching space can become available.
                unavailableRequestTypes.add(requirements);
                continue;
            }
            long sessionId = createSession(entry, space, at);
            currentSessions.add(sessions.findById(sessionId).orElseThrow());
            available.taken.add(space.id());
            var assigned = entry.assign(sessionId, at);
            entryQueueRequests.set(index, assigned);
            reservedEntries.put(sessionId, assigned);
            waitingPlates.remove(entry.request().licensePlate());
            iterator.remove();
        }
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
        return List.copyOf(occupancyByZone().values());
    }

    /**
     * Lists current and resolved 80 percent zone warning periods.
     *
     * @return a snapshot of zone warning history
     */
    public synchronized List<ZoneOccupancyAlert> zoneOccupancyAlerts() {
        return List.copyOf(zoneAlerts);
    }

    /**
     * Returns current and resolved 90 percent allocation pauses in detection order.
     */
    public synchronized List<ZoneOccupancyAlert> zoneAllocationPauses() {
        return List.copyOf(zoneAllocationPauses);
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
        return database == null ? sessions.findAll().stream()
                .filter(visit -> visit.status() != ParkingSession.Status.EXITED).toList()
                : database.activeVisits();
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

    private static Map<String, Integer> configuredZoneCapacities(ParkingLayout layout) {
        Map<String, Integer> capacities = new LinkedHashMap<>();
        if (layout == null) {
            return Map.of();
        }
        for (var zone : layout.zones()) {
            int capacity = (int) layout.spaces().stream()
                    .filter(space -> layout.positionOf(space.id()).zoneCode().equals(zone.code()))
                    .count();
            if (capacity == 0) {
                throw new IllegalArgumentException("Configured zone has no parking spaces: " + zone.code());
            }
            capacities.put(zone.code(), capacity);
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(capacities));
    }

    private Map<String, ZoneOccupancy> occupancyByZone() {
        requireConfiguredLayout();
        Map<String, ZoneOccupancy> result = new LinkedHashMap<>();
        zoneCapacities.forEach((zoneCode, capacity) -> result.put(zoneCode,
                new ZoneOccupancy(zoneCode, occupiedByZone.getOrDefault(zoneCode, 0), capacity)));
        return result;
    }

    private record OverstayCheck(ParkingSession session, SpaceOccupancy occupancy, Instant limit) {}

    private void trackOccupancy(ParkingSession session) {
        var occupancy = session.lastOccupancy();
        changeOccupancy(occupancy.spaceId(), 1);
        if (!occupancy.correctlyParked()) wronglyParked.put(session.id(), session);
        if (session.overstayPenalty() == null) {
            Instant parkedAt = occupancy.parkedAt();
            Instant limit = parkedAt.plus(session.request().intendedStay().minus(session.occupiedDurationThrough(parkedAt)));
            overstayChecks.add(new OverstayCheck(session, occupancy, limit));
        }
    }

    private void changeOccupancy(long spaceId, int delta) {
        if (layout != null) occupiedByZone.merge(layout.positionOf(spaceId).zoneCode(), delta, Integer::sum);
    }

    private boolean acceptsNewAssignment(ParkingSpace candidate, Map<String, ZoneOccupancy> occupancy) {
        if (layout == null) {
            return true;
        }
        String zoneCode = layout.positionOf(candidate.id()).zoneCode();
        return !occupancy.get(zoneCode).allocationPaused();
    }

    private void requireConfiguredLayout() {
        if (layout == null) {
            throw new IllegalStateException("Zone occupancy requires a configured parking layout");
        }
    }

    private void updateZoneOccupancyAlerts(Instant at) {
        if (layout == null) {
            return;
        }
        Map<String, ZoneOccupancy> occupancy = occupancyByZone();
        occupancy.forEach((zoneCode, status) -> {
            updateThreshold(status, at, status.warningActive(), zoneAlerts, activeZoneAlerts, 80);
            updateThreshold(status, at, status.allocationPaused(), zoneAllocationPauses, activeZoneAllocationPauses, 90);
        });
    }

    private void updateThreshold(ZoneOccupancy zone, Instant at, boolean active,
                                 List<ZoneOccupancyAlert> history, Map<String, Integer> activeAlerts, int threshold) {
        String zoneCode = zone.zoneCode();
        Integer index = activeAlerts.get(zoneCode);
        if (active && index == null) {
            activeAlerts.put(zoneCode, history.size());
            history.add(new ZoneOccupancyAlert(zoneCode, zone.occupiedSpaces(), zone.capacity(), at, null));
            if (database != null) database.zoneAlert(history.getLast(), threshold);
        } else if (!active && index != null) {
            history.set(index, history.get(index).resolve(at));
            if (database != null) database.zoneAlert(history.get(index), threshold);
            activeAlerts.remove(zoneCode);
        }
    }

    /**
     * Checks the space against the requested vehicle, facilities, stay length, and user permissions.
     *
     * @param space    the candidate parking space
     * @param requirements the vehicle, stay, facilities and parking privileges
     * @return whether the space meets the allocation rules
     */
    private boolean matchesRequest(ParkingSpace space, Requirements requirements) {
        if (space.vehicleType() != requirements.vehicleType
                || (requirements.charging && !space.hasCharger())
                || space.accessible() != requirements.accessible) {
            return false;
        }

        // Exactly three days is a short stay. Longer stays use only the long-term section.
        if (requirements.longStay) {
            return space.category() == SpaceCategory.LONG_TERM;
        }

        // Large vehicles use commercial spaces for short stays. Staff may also use general-use spaces.
        if (requirements.vehicleType == VehicleType.LARGE_VEHICLE) {
            return space.category() == SpaceCategory.COMMERCIAL;
        }
        return switch (space.category()) {
            case GENERAL_USE -> true;
            case AIRPORT_EMPLOYEE -> requirements.userType == UserType.AIRPORT_EMPLOYEE;
            case AIRLINE_STAFF -> requirements.userType == UserType.AIRLINE_STAFF;
            case COMMERCIAL, LONG_TERM -> false;
        };
    }

    /**
     * Records the vehicle crossing the entrance barrier.
     *
     * @param sessionId the parking session ID
     * @param at        the timestamp of the event or operation
     */
    public synchronized void confirmEntry(long sessionId, Instant at) {
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
                confirmEntry(sessionId, at);
                return null;
            });
            return;
        }
        ParkingSession session = requireSession(sessionId);
        session.confirmEntry(at);
        sessions.save(session);
        reservedEntries.remove(sessionId);
        if (session.userType() == UserType.TRANSPORT_OPERATOR) {
            var pass = billing.activatePass(session, at);
            if (database != null) database.pass(pass);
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
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
        updateZoneOccupancyAlerts(at);
    }

    /**
     * Ends the session's current occupancy and checks any move deadline.
     *
     * @param sessionId the parking session ID
     * @param at        the timestamp of the event or operation
     */
    public synchronized void confirmSpaceDeparture(long sessionId, Instant at) {
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
        changeOccupancy(session.lastOccupancy().spaceId(), -1);
        wronglyParked.remove(session.id());
        if (!session.lastOccupancy().correctlyParked()) {
            wrongParking.checkDeadline(session.id(), at);
        }
        assessOverstay(session, at);
        sessions.save(session);
        updateZoneOccupancyAlerts(at);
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
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
        if (database != null && session.settledCharge() != null
                && session.settledCharge().monthlyParkingFee().signum() > 0) {
            database.bill(billing.monthlyBill(session.userId(), YearMonth.from(at.atZone(database.timeZone()))));
        }
        if (releasesSpace) {
            processWaitingEntryRequests(at);
        }
        if (database != null && manualRun) database.manualProgress(at);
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
        if (database != null && !database.inTransaction()) {
            return database.transaction(() -> debitMonthlyBill(userId, month, at));
        }
        var bill = billing.debitMonthlyBill(userId, month, at);
        if (database != null) database.bill(bill);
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
        if (database != null && !database.inTransaction()) {
            return database.transaction(() -> confirmAccessibleSpaceViolation(sessionId, spaceId, officerId, at));
        }
        Objects.requireNonNull(at, "Verification time is required");
        ParkingSession session = requireSession(sessionId);
        if (officers.stream().noneMatch(officer -> officer.id() == officerId)) {
            throw new IllegalArgumentException("Unknown patrol officer: " + officerId);
        }
        if (!session.occupiesSpace(spaceId) || at.isBefore(session.lastOccupancy().parkedAt())) {
            throw new IllegalArgumentException("Report does not match a current occupancy at the verification time");
        }
        boolean accessibleSpace = spaces.stream().anyMatch(space -> space.id() == spaceId && space.accessible());
        if (!accessibleSpace || session.request().hasAccessiblePermit()) {
            throw new IllegalArgumentException("Occupancy is not an unauthorized use of an accessible space");
        }
        ParkingPenalty.Type type = ParkingPenalty.Type.UNAUTHORIZED_ACCESSIBLE_SPACE_USE;
        ParkingPenalty penalty = session.recordAccessibleSpaceViolation(
                new ParkingPenalty(type, pricing.fineAmount(type), at, spaceId, officerId));
        sessions.save(session);
        return penalty;
    }

    /**
     * Checks parked vehicles against their declared parking durations at the supplied simulation time.
     *
     * @param at the current simulation time
     */
    public synchronized void checkParkingOverstays(Instant at) {
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
        if (database != null) database.overstay(session.id(), session.overstayPenalty());
        return true;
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
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
        if (database != null && !database.inTransaction()) {
            database.transaction(() -> {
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
