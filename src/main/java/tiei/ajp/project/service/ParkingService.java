/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import tiei.ajp.project.model.ParkingLayout;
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
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.model.ZoneOccupancy;
import tiei.ajp.project.model.ZoneOccupancyAlert;
import tiei.ajp.project.repository.InMemorySecurityIncidentRepository;
import tiei.ajp.project.repository.ParkingSessionRepository;
import tiei.ajp.project.repository.SecurityIncidentRepository;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Coordinates space allocation and parking events. The session validates state transitions and the repository saves the results.
 */
public class ParkingService {
    private static final Duration LONG_STAY_THRESHOLD = Duration.ofDays(3);
    private static final Duration TRANSPORT_OPERATOR_STAY_LIMIT = Duration.ofHours(24);

    private final ParkingLayout layout;
    private final Map<String, Integer> zoneCapacities;
    private final List<ParkingSpace> spaces;
    private final ParkingSessionRepository sessions;
    private final WrongParkingService wrongParking;
    private final List<ZoneOccupancyAlert> zoneAlerts = new ArrayList<>();
    private final Map<String, Integer> activeZoneAlerts = new HashMap<>();
    private final List<EntryQueueRequest> entryQueueRequests = new ArrayList<>();
    private long nextEntryRequestId = 1;

    public ParkingService(ParkingLayout layout, ParkingSessionRepository sessions) {
        this(layout, layout.spaces(), sessions, new InMemorySecurityIncidentRepository(), List.of(),
                Duration.ofMinutes(3), new BigDecimal("50.00"));
    }

    public ParkingService(ParkingLayout layout, ParkingSessionRepository sessions,
                          SecurityIncidentRepository incidents, List<PatrolOfficer> officers,
                          Duration moveGracePeriod, BigDecimal wrongParkingFine) {
        this(layout, layout.spaces(), sessions, incidents, officers, moveGracePeriod, wrongParkingFine);
    }

    public ParkingService(List<ParkingSpace> spaces, ParkingSessionRepository sessions) {
        this(null, spaces, sessions, new InMemorySecurityIncidentRepository(), List.of(),
                Duration.ofMinutes(3), new BigDecimal("50.00"));
    }

    public ParkingService(List<ParkingSpace> spaces, ParkingSessionRepository sessions,
                          SecurityIncidentRepository incidents, List<PatrolOfficer> officers,
                          Duration moveGracePeriod, BigDecimal wrongParkingFine) {
        this(null, spaces, sessions, incidents, officers, moveGracePeriod, wrongParkingFine);
    }

    private ParkingService(ParkingLayout layout, List<ParkingSpace> spaces, ParkingSessionRepository sessions,
                           SecurityIncidentRepository incidents, List<PatrolOfficer> officers,
                           Duration moveGracePeriod, BigDecimal wrongParkingFine) {
        this.layout = layout;
        this.spaces = List.copyOf(spaces);
        this.sessions = sessions;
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

        ParkingSpace space = findAvailableSpace(request, user, existingSessions);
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
        if (userType == UserType.TRANSPORT_OPERATOR
                && request.intendedStay().compareTo(TRANSPORT_OPERATOR_STAY_LIMIT) > 0) {
            throw new IllegalArgumentException("Transport operator stays cannot exceed 24 hours");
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
                                            List<ParkingSession> existingSessions) {
        UserType userType = user == null ? UserType.OCCASIONAL : user.type();
        Map<String, ZoneOccupancy> occupancy = layout == null
                ? Map.of() : occupancyByZone(existingSessions);
        List<ParkingSpace> candidates = spaces.stream()
                .filter(candidate -> matchesRequest(candidate, request, userType))
                .filter(candidate -> acceptsNewAssignment(candidate, occupancy))
                .filter(candidate -> existingSessions.stream().noneMatch(session ->
                        reservesSpace(session, candidate.id()) || session.occupiesSpace(candidate.id())))
                .toList();
        if (candidates.isEmpty()) {
            return null;
        }
        if (request.destinationHallCode() == null) {
            return candidates.getFirst();
        }
        return candidates.stream()
                .min(Comparator.comparingDouble(candidate -> layout.walkingDistanceToHallMeters(
                        candidate.id(), request.destinationHallCode())))
                .orElseThrow();
    }

    private long createSession(ParkingRequest request, ParkingUser user, ParkingSpace space, Instant at) {
        long sessionId = sessions.nextId();
        sessions.save(new ParkingSession(sessionId, space.id(), at, user, request));
        return sessionId;
    }

    private void processWaitingEntryRequests(Instant at) {
        if (layout == null || entryQueueRequests.isEmpty()) {
            return;
        }
        List<ParkingSession> currentSessions = new ArrayList<>(sessions.findAll());
        for (int index = 0; index < entryQueueRequests.size(); index++) {
            EntryQueueRequest entry = entryQueueRequests.get(index);
            if (!entry.waiting() || entry.requestedAt().isAfter(at)) {
                continue;
            }
            ParkingSpace space = findAvailableSpace(entry.request(), entry.user(), currentSessions);
            if (space == null) {
                continue;
            }
            long sessionId = createSession(entry.request(), entry.user(), space, at);
            currentSessions.add(sessions.findById(sessionId).orElseThrow());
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
            Integer alertIndex = activeZoneAlerts.get(zoneCode);
            if (status.warningActive() && alertIndex == null) {
                activeZoneAlerts.put(zoneCode, zoneAlerts.size());
                zoneAlerts.add(new ZoneOccupancyAlert(zoneCode, status.occupiedSpaces(), status.capacity(), at, null));
            } else if (!status.warningActive() && alertIndex != null) {
                zoneAlerts.set(alertIndex, zoneAlerts.get(alertIndex).resolve(at));
                activeZoneAlerts.remove(zoneCode);
            }
        });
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
        if (spaces.stream().noneMatch(space -> space.id() == observedSpaceId)) {
            throw new IllegalArgumentException("Unknown parking space: " + observedSpaceId);
        }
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
        ParkingSession session = requireSession(sessionId);
        session.confirmExitArrival(at);
        wrongParking.onExitArrival(sessionId, at);
        sessions.save(session);
    }

    /**
     * Records payment after checking for pending occupancy reviews.
     *
     * @param sessionId the parking session ID
     * @param at        the timestamp of the event or operation
     */
    public synchronized void confirmPayment(long sessionId, Instant at) {
        ParkingSession session = requireSession(sessionId);
        if (wrongParking.needsReview(sessionId)) {
            throw new IllegalStateException("Wrong parking requires review before settlement");
        }
        if (session.status() == ParkingSession.Status.LEFT_SPACE) {
            confirmExitArrival(sessionId, at);
        }
        session.confirmPayment(at);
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
        session.confirmExit(at);
        sessions.save(session);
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
}
