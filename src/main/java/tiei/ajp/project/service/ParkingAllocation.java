/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.model.ZoneOccupancy;

/**
 * Ranks eligible spaces and applies the allocation rules for the current parking state.
 */
public class ParkingAllocation {
    private static final Duration LONG_STAY_THRESHOLD = Duration.ofDays(3);

    private final ParkingLayout layout;
    private final List<ParkingSpace> spaces;
    private final Map<Long, ParkingSpace> spacesById;
    private final Set<Long> unavailableSpaces;
    private final Map<AllocationOrder, List<RankedSpace>> rankedSpaces = new HashMap<>();

    ParkingAllocation(ParkingLayout layout, List<ParkingSpace> spaces, Map<Long, ParkingSpace> spacesById,
                      Set<Long> unavailableSpaces) {
        this.layout = layout;
        this.spaces = spaces;
        this.spacesById = spacesById;
        this.unavailableSpaces = unavailableSpaces;
    }

    record Requirements(UserType userType, VehicleType vehicleType, boolean charging,
                        boolean accessible, boolean longStay) {
        static Requirements from(ParkingRequest request, ParkingUser user) {
            return new Requirements(user == null ? UserType.OCCASIONAL : user.type(), request.vehicleType(),
                    request.needsCharging(), request.needsAccessibleSpace(),
                    request.intendedStay().compareTo(LONG_STAY_THRESHOLD) > 0);
        }
    }

    private record AllocationOrder(Requirements requirements, String hall, boolean farther) {
    }

    private record RankedSpace(ParkingSpace space, double distance) {
    }

    record Availability(Map<String, ZoneOccupancy> occupancy, Set<Long> taken) {
        void reserve(ParkingSpace space) {
            taken.add(space.id());
        }
    }

    ParkingSpace findAvailableSpace(ParkingRequest request, ParkingUser user,
                                    List<ParkingSession> existingSessions, Instant at,
                                    Map<String, ZoneOccupancy> occupancy) {
        return findAvailableSpace(request, Requirements.from(request, user), existingSessions, at,
                availability(existingSessions, occupancy));
    }

    /**
     * Collects occupied and reserved spaces together with the current zone occupancy readings.
     *
     * @param existingSessions the current parking sessions
     * @param occupancy the current occupancy reading for each zone
     * @return the current set of unavailable assignments and the occupancy readings by zone
     */
    Availability availability(List<ParkingSession> existingSessions, Map<String, ZoneOccupancy> occupancy) {
        Set<Long> taken = new HashSet<>();
        for (ParkingSession session : existingSessions) {
            if (session.holdsSpace()) taken.add(session.spaceId());
            if (session.status() == ParkingSession.Status.PARKED) taken.add(session.lastOccupancy().spaceId());
        }
        return new Availability(occupancy, taken);
    }

    /**
     * Precomputes the order of eligible spaces for a request category and preferred destination.
     *
     * @param order the vehicle requirements and destination preference used to rank spaces
     * @return the eligible spaces and their distances in allocation order
     */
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

    ParkingSpace findAvailableSpace(ParkingRequest request, Requirements requirements,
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

    private boolean acceptsNewAssignment(ParkingSpace candidate, Map<String, ZoneOccupancy> occupancy) {
        if (layout == null) {
            return true;
        }
        String zoneCode = layout.positionOf(candidate.id()).zoneCode();
        return !occupancy.get(zoneCode).allocationPaused();
    }

    /**
     * Checks the space against the requested vehicle, facilities, stay length, and user permissions.
     *
     * @param space        the candidate parking space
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
}
