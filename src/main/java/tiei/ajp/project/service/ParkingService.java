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
import tiei.ajp.project.repository.InMemorySecurityIncidentRepository;
import tiei.ajp.project.repository.ParkingSessionRepository;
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
    private long nextEntryRequestId = 1;

    public ParkingService(ParkingLayout layout, ParkingSessionRepository sessions) {
        this(layout, layout.spaces(), sessions, new InMemorySecurityIncidentRepository(), List.of(),
                Duration.ofMinutes(3), ParkingPricingLoader.loadDefault(), null);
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

    public ParkingService(List<ParkingSpace> spaces, ParkingSessionRepository sessions) {
        this(null, spaces, sessions, new InMemorySecurityIncidentRepository(), List.of(),
                Duration.ofMinutes(3), ParkingPricingLoader.loadDefault(), null);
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
        this.layout = layout;
        this.spaces = List.copyOf(spaces);
        Map<Long, ParkingSpace> indexedSpaces = new HashMap<>();
        this.spaces.forEach(space -> indexedSpaces.put(space.id(), space));
        spacesById = Map.copyOf(indexedSpaces);
        this.sessions = sessions;
        this.officers = List.copyOf(officers);
        this.pricing = Objects.requireNonNull(pricing, "Pricing is required");
        this.pricingService = new ParkingPricingService(pricing);
        this.billing = new ParkingBillingService(pricing, sessions, ZoneId.of("Asia/Shanghai"));
        BigDecimal wrongParkingFine = wrongParkingFineOverride == null
                ? pricing.fineAmount(ParkingPenalty.Type.WRONG_PARKING) : wrongParkingFineOverride;
        this.wrongParking = new WrongParkingService(incidents, officers, moveGracePeriod, wrongParkingFine);
        this.zoneCapacities = configuredZoneCapacities(layout);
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
        Objects.requireNonNull(request, "Parking request is required");
        Objects.requireNonNull(at, "Reservation time is required");
        validateRequest(request, user);

        List<ParkingSession> existingSessions = sessions.findAll();
        if (hasActiveSession(existingSessions, request.licensePlate())
                || hasWaitingEntryRequest(request.licensePlate())) {
            throw new IllegalStateException("Vehicle already has an active parking session");
        }

        ParkingSpace space = findAvailableSpace(request, user, existingSessions, at);
        if (space == null) {
            throw new IllegalStateException("No available parking space matches the request");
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
        Objects.requireNonNull(request, "Parking request is required");
        Objects.requireNonNull(gateCode, "Gate code is required");
        Objects.requireNonNull(at, "Entry request time is required");
        requireConfiguredLayout();
        validateRequest(request, user);

        String normalizedGateCode = gateCode.strip().toUpperCase(Locale.ROOT);
        if (!layout.gates().containsKey(normalizedGateCode)) {
            throw new IllegalArgumentException("Unknown gate: " + normalizedGateCode);
        }
        List<ParkingSession> existingSessions = sessions.findAll();
        if (hasActiveSession(existingSessions, request.licensePlate())
                || hasWaitingEntryRequest(request.licensePlate())) {
            throw new IllegalStateException("Vehicle already has an active parking session or entry request");
        }

        EntryQueueRequest queued = new EntryQueueRequest(nextEntryRequestId++, request, user,
                normalizedGateCode, at, EntryQueueRequest.Status.WAITING, null, null);
        entryQueueRequests.add(queued);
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
        return currentSessions.stream().anyMatch(session -> session.plate().equals(plate)
                && session.status() != ParkingSession.Status.EXITED);
    }

    private boolean hasWaitingEntryRequest(String plate) {
        return entryQueueRequests.stream().anyMatch(entry -> entry.waiting()
                && entry.request().licensePlate().equals(plate));
    }

    private ParkingSpace findAvailableSpace(ParkingRequest request, ParkingUser user,
                                            List<ParkingSession> existingSessions, Instant at) {
        return findAvailableSpace(request, user, existingSessions, at, availableSpaces(existingSessions));
    }

    private List<ParkingSpace> availableSpaces(List<ParkingSession> existingSessions) {
        Map<String, ZoneOccupancy> occupancy = layout == null
                ? Map.of() : occupancyByZone(existingSessions);
        Set<Long> taken = new HashSet<>();
        for (ParkingSession session : existingSessions) {
            if (session.holdsSpace()) taken.add(session.spaceId());
            if (session.status() == ParkingSession.Status.PARKED) taken.add(session.lastOccupancy().spaceId());
        }
        return spaces.stream()
                .filter(candidate -> acceptsNewAssignment(candidate, occupancy))
                .filter(candidate -> !unavailableSpaces.contains(candidate.id()))
                .filter(candidate -> !taken.contains(candidate.id()))
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
    }

    private ParkingSpace findAvailableSpace(ParkingRequest request, ParkingUser user,
                                            List<ParkingSession> existingSessions, Instant at,
                                            List<ParkingSpace> availableSpaces) {
        UserType userType = user == null ? UserType.OCCASIONAL : user.type();
        List<ParkingSpace> candidates = availableSpaces.stream()
                .filter(candidate -> matchesRequest(candidate, request, userType)).toList();
        if (candidates.isEmpty()) {
            return null;
        }
        if (request.destinationHallCode() == null) {
            return candidates.getFirst();
        }
        String hall = request.destinationHallCode();
        if (request.prefersFartherSpace(at)) {
            return candidates.stream().max(Comparator.comparingDouble(
                            (ParkingSpace space) -> layout.walkingDistanceToHallMeters(space.id(), hall)))
                    .orElseThrow();
        }
        Comparator<ParkingSpace> distance = Comparator.comparingDouble(
                candidate -> layout.walkingDistanceToHallMeters(candidate.id(), hall));
        ParkingSpace closest = candidates.stream().min(distance).orElseThrow();
        boolean simultaneousArrivals = existingSessions.stream()
                .anyMatch(session -> session.reservedAt().equals(at));
        if (!simultaneousArrivals) return closest;
        double nearest = layout.walkingDistanceToHallMeters(closest.id(), hall);
        Map<Long, Long> aisleLoads = new HashMap<>();
        for (ParkingSession session : existingSessions) {
            Long assignedAisleId = null;
            if (session.holdsSpace()) {
                ParkingSpace assigned = spacesById.get(session.spaceId());
                if (assigned != null) {
                    assignedAisleId = assigned.aisleId();
                    aisleLoads.merge(assignedAisleId, 1L, Long::sum);
                }
            }
            if (session.status() == ParkingSession.Status.PARKED) {
                ParkingSpace occupied = spacesById.get(session.lastOccupancy().spaceId());
                if (occupied != null && !Objects.equals(assignedAisleId, occupied.aisleId())) {
                    aisleLoads.merge(occupied.aisleId(), 1L, Long::sum);
                }
            }
        }
        return candidates.stream()
                .filter(candidate -> layout.walkingDistanceToHallMeters(candidate.id(), hall) <= nearest + 25)
                .min(Comparator.comparingLong((ParkingSpace candidate) ->
                                aisleLoads.getOrDefault(candidate.aisleId(), 0L))
                        .thenComparing(distance))
                .orElse(closest);
    }

    private long createSession(ParkingRequest request, ParkingUser user, ParkingSpace space, Instant at) {
        long sessionId = sessions.nextId();
        sessions.save(new ParkingSession(sessionId, space.id(), at, user, request));
        return sessionId;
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

    public synchronized ParkingSession findActiveSessionByPlate(String plate) {
        String normalizedPlate = Objects.requireNonNull(plate, "License plate is required").strip().toUpperCase(Locale.ROOT);
        return sessions.findAll().stream()
                .filter(session -> session.plate().equals(normalizedPlate))
                .filter(session -> session.status() != ParkingSession.Status.EXITED)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("No active session for plate: " + plate));
    }

    private void processWaitingEntryRequests(Instant at) {
        if (layout == null || entryQueueRequests.stream().noneMatch(EntryQueueRequest::waiting)) {
            return;
        }
        List<ParkingSession> currentSessions = new ArrayList<>(sessions.findAll());
        List<ParkingSpace> availableSpaces = availableSpaces(currentSessions);
        Set<List<?>> unavailableRequestTypes = new HashSet<>();
        for (int index = 0; index < entryQueueRequests.size(); index++) {
            EntryQueueRequest entry = entryQueueRequests.get(index);
            if (!entry.waiting() || entry.requestedAt().isAfter(at)) {
                continue;
            }
            ParkingRequest request = entry.request();
            UserType userType = entry.user() == null ? UserType.OCCASIONAL : entry.user().type();
            List<?> requirements = List.of(userType, request.vehicleType(), request.needsCharging(),
                    request.needsAccessibleSpace(), request.intendedStay().compareTo(LONG_STAY_THRESHOLD) > 0);
            if (unavailableRequestTypes.contains(requirements)) {
                continue;
            }
            ParkingSpace space = findAvailableSpace(request, entry.user(), currentSessions, at, availableSpaces);
            if (space == null) {
                // Only reservations are added during this pass, so no matching space can become available.
                unavailableRequestTypes.add(requirements);
                continue;
            }
            long sessionId = createSession(entry.request(), entry.user(), space, at);
            currentSessions.add(sessions.findById(sessionId).orElseThrow());
            availableSpaces.remove(space);
            entryQueueRequests.set(index, entry.assign(sessionId, at));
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
        return List.copyOf(occupancyByZone(sessions.findAll()).values());
    }

    /**
     * Lists current and resolved 80 percent zone warning periods.
     *
     * @return a snapshot of zone warning history
     */
    public synchronized List<ZoneOccupancyAlert> zoneOccupancyAlerts() {
        return List.copyOf(zoneAlerts);
    }

    /** Returns current and resolved 90 percent allocation pauses in detection order. */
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

    private Map<String, ZoneOccupancy> occupancyByZone(List<ParkingSession> currentSessions) {
        requireConfiguredLayout();
        Map<String, Integer> occupied = new HashMap<>();
        for (ParkingSession session : currentSessions) {
            if (session.status() == ParkingSession.Status.PARKED) {
                String zoneCode = layout.positionOf(session.lastOccupancy().spaceId()).zoneCode();
                occupied.merge(zoneCode, 1, Integer::sum);
            }
        }
        Map<String, ZoneOccupancy> result = new LinkedHashMap<>();
        zoneCapacities.forEach((zoneCode, capacity) -> result.put(zoneCode,
                new ZoneOccupancy(zoneCode, occupied.getOrDefault(zoneCode, 0), capacity)));
        return result;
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
        Map<String, ZoneOccupancy> occupancy = occupancyByZone(sessions.findAll());
        occupancy.forEach((zoneCode, status) -> {
            updateThreshold(status, at, status.warningActive(), zoneAlerts, activeZoneAlerts);
            updateThreshold(status, at, status.allocationPaused(), zoneAllocationPauses, activeZoneAllocationPauses);
        });
    }

    private static void updateThreshold(ZoneOccupancy zone, Instant at, boolean active,
                                        List<ZoneOccupancyAlert> history, Map<String, Integer> activeAlerts) {
        String zoneCode = zone.zoneCode();
        Integer index = activeAlerts.get(zoneCode);
        if (active && index == null) {
            activeAlerts.put(zoneCode, history.size());
            history.add(new ZoneOccupancyAlert(zoneCode, zone.occupiedSpaces(), zone.capacity(), at, null));
        } else if (!active && index != null) {
            history.set(index, history.get(index).resolve(at));
            activeAlerts.remove(zoneCode);
        }
    }

    /**
     * Checks the space against the requested vehicle, facilities, stay length, and user permissions.
     *
     * @param space    the candidate parking space
     * @param request  the driver's entry request
     * @param userType the category used to check parking privileges
     * @return whether the space meets the allocation rules
     */
    private boolean matchesRequest(ParkingSpace space, ParkingRequest request, UserType userType) {
        if (space.vehicleType() != request.vehicleType()
                || (request.needsCharging() && !space.hasCharger())
                || space.accessible() != request.needsAccessibleSpace()) {
            return false;
        }

        // Exactly three days is a short stay. Longer stays use only the long-term section.
        boolean longStay = request.intendedStay().compareTo(LONG_STAY_THRESHOLD) > 0;
        if (longStay) {
            return space.category() == SpaceCategory.LONG_TERM;
        }

        // Large vehicles use commercial spaces for short stays. Staff may also use general-use spaces.
        if (request.vehicleType() == VehicleType.LARGE_VEHICLE) {
            return space.category() == SpaceCategory.COMMERCIAL;
        }
        return switch (space.category()) {
            case GENERAL_USE -> true;
            case AIRPORT_EMPLOYEE -> userType == UserType.AIRPORT_EMPLOYEE;
            case AIRLINE_STAFF -> userType == UserType.AIRLINE_STAFF;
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
        ParkingSession session = requireSession(sessionId);
        session.confirmEntry(at);
        sessions.save(session);
        if (session.userType() == UserType.TRANSPORT_OPERATOR) {
            billing.activatePass(session, at);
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
        ParkingSession session = requireSession(sessionId);
        requireSpace(observedSpaceId);
        List<ParkingSession> otherSessions = sessions.findAll().stream()
                .filter(other -> other.id() != sessionId).toList();
        if (otherSessions.stream().anyMatch(other -> other.occupiesSpace(observedSpaceId))) {
            throw new IllegalStateException("Space already has a confirmed occupant");
        }

        boolean assignedToAnother = otherSessions.stream().anyMatch(other -> reservesSpace(other, observedSpaceId));
        boolean correctlyParked = observedSpaceId == session.spaceId() && !assignedToAnother;
        session.confirmParking(observedSpaceId, at, correctlyParked);
        if (correctlyParked) {
            wrongParking.close(sessionId, true, at);
        } else {
            // If the vehicle parks incorrectly again, its original space may already be reserved for another vehicle.
            boolean assignedSpaceTaken = otherSessions.stream().anyMatch(other ->
                    reservesSpace(other, session.spaceId()) || other.occupiesSpace(session.spaceId()));
            if (!assignedSpaceTaken) {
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
        ParkingSession session = requireSession(sessionId);
        billing.checkExitMonth(session, at);
        boolean releasesSpace = session.holdsSpace();
        session.confirmExit(at);
        sessions.save(session);
        if (releasesSpace) {
            processWaitingEntryRequests(at);
        }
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
        return billing.debitMonthlyBill(userId, month, at);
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
        Objects.requireNonNull(at, "Check time is required");
        for (ParkingSession session : sessions.findAll()) {
            if (session.status() == ParkingSession.Status.PARKED && assessOverstay(session, at)) {
                sessions.save(session);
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
        wrongParking.report(incidentId, message);
    }

    /**
     * Checks vehicles still occupying wrong spaces after device events have been processed through the given time.
     *
     * @param at the timestamp of the event or operation
     */
    public synchronized void checkMoveDeadlines(Instant at) {
        for (ParkingSession session : sessions.findAll()) {
            if (session.status() == ParkingSession.Status.PARKED) {
                SpaceOccupancy occupancy = session.lastOccupancy();
                if (!occupancy.correctlyParked() && !occupancy.parkedAt().isAfter(at)) {
                    wrongParking.checkDeadline(session.id(), at);
                }
            }
        }
    }

    /**
     * Flags a wrong-parking incident for manual review.
     *
     * @param incidentId the security incident ID
     */
    public synchronized void reportOccupancyUncertain(long incidentId) {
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
        if (spaces.stream().noneMatch(space -> space.id() == spaceId)) {
            throw new IllegalArgumentException("Unknown parking space: " + spaceId);
        }
    }
}
