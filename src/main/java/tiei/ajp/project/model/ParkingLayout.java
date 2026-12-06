/*
 * Group members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Static parking inventory and estimated distances for one configured airport. */
public class ParkingLayout {
    private final String airportCode;
    private final String airportName;
    private final Map<String, Long> hallIds;
    private final List<ParkingZone> zones;
    private final List<ParkingAisle> aisles;
    private final List<ParkingSpace> spaces;
    private final Map<String, ZoneGeometry> geometry;
    private final Map<String, Gate> gates;
    private final Map<Long, Position> positions;
    private final double junctionToZoneEntrance;
    private final double zoneExitToHall;

    public ParkingLayout(String airportCode, String airportName, Map<String, Long> hallIds,
                         List<ParkingZone> zones, List<ParkingAisle> aisles, List<ParkingSpace> spaces,
                         Map<String, ZoneGeometry> geometry, Map<String, Gate> gates, Map<Long, Position> positions,
                         double junctionToZoneEntrance, double zoneExitToHall) {
        this.airportCode = airportCode;
        this.airportName = airportName;
        this.hallIds = Collections.unmodifiableMap(new LinkedHashMap<>(hallIds));
        this.zones = List.copyOf(zones);
        this.aisles = List.copyOf(aisles);
        this.spaces = List.copyOf(spaces);
        this.geometry = Map.copyOf(geometry);
        this.gates = Collections.unmodifiableMap(new LinkedHashMap<>(gates));
        this.positions = Map.copyOf(positions);
        this.junctionToZoneEntrance = junctionToZoneEntrance;
        this.zoneExitToHall = zoneExitToHall;
    }

    public String airportCode() {
        return airportCode;
    }

    public String airportName() {
        return airportName;
    }

    public List<String> hallCodes() {
        return List.copyOf(hallIds.keySet());
    }

    public Map<String, Long> hallIds() {
        return hallIds;
    }

    public Map<String, Gate> gates() {
        return gates;
    }

    public List<ParkingZone> zones() {
        return zones;
    }

    public List<ParkingAisle> aisles() {
        return aisles;
    }

    public List<ParkingSpace> spaces() {
        return spaces;
    }

    public double zoneWidthMeters(String zoneCode) {
        return requireZone(zoneCode).width;
    }

    public double zoneDepthMeters(String zoneCode) {
        return requireZone(zoneCode).depth;
    }

    public double drivingDistanceToZoneMeters(String gateCode, String zoneCode) {
        Gate gate = gates.get(gateCode);
        if (gate == null) {
            throw new IllegalArgumentException("Unknown gate: " + gateCode);
        }
        ZoneGeometry zone = requireZone(zoneCode);
        return gate.distanceToJunction + Math.abs(requireZone(gate.nearZone).centerX - zone.centerX)
                + junctionToZoneEntrance + zone.entranceSetback;
    }

    /** Uses the front access line and the closest route through either end of the parking aisle. */
    public double drivingDistanceToSpaceMeters(String gateCode, long spaceId) {
        Position position = positionOf(spaceId);
        return drivingDistanceToZoneMeters(gateCode, position.zoneCode) + position.drivingFromEntrance;
    }

    public double walkingDistanceFromZoneExitMeters(String zoneCode, String hallCode) {
        ZoneGeometry origin = requireZone(zoneCode);
        double shortest = Double.POSITIVE_INFINITY;
        for (ParkingZone zone : zones) {
            if (zone.hallCodes().contains(hallCode)) {
                double crossZone = Math.abs(origin.centerX - requireZone(zone.code()).centerX);
                shortest = Math.min(shortest, crossZone + zoneExitToHall);
            }
        }
        if (!Double.isFinite(shortest)) {
            throw new IllegalArgumentException("Unknown or unserved hall: " + hallCode);
        }
        return shortest;
    }

    /** Walks out of the block on either side and follows the rear walkway to the hall elevator. */
    public double walkingDistanceToHallMeters(long spaceId, String hallCode) {
        Position position = positionOf(spaceId);
        return position.walkingToZoneExit + walkingDistanceFromZoneExitMeters(position.zoneCode, hallCode);
    }

    private ZoneGeometry requireZone(String zoneCode) {
        ZoneGeometry zone = geometry.get(zoneCode);
        if (zone == null) {
            throw new IllegalArgumentException("Unknown zone: " + zoneCode);
        }
        return zone;
    }

    public Position positionOf(long spaceId) {
        Position position = positions.get(spaceId);
        if (position == null) {
            throw new IllegalArgumentException("Unknown space ID: " + spaceId);
        }
        return position;
    }

    public static class ZoneGeometry {
        private final double width;
        private final double depth;
        private final double centerX;
        private final double entranceSetback;

        public ZoneGeometry(double width, double depth, double centerX, double entranceSetback) {
            this.width = width;
            this.depth = depth;
            this.centerX = centerX;
            this.entranceSetback = entranceSetback;
        }
    }

    public static class Gate {
        private final long id;
        private final String side;
        private final String nearZone;
        private final double distanceToJunction;

        public Gate(long id, String side, String nearZone, double distanceToJunction) {
            this.id = id;
            this.side = side;
            this.nearZone = nearZone;
            this.distanceToJunction = distanceToJunction;
        }

        public long id() {
            return id;
        }

        public String side() {
            return side;
        }

        public String nearZone() {
            return nearZone;
        }

        public double distanceToJunctionMeters() {
            return distanceToJunction;
        }
    }

    public static class Position {
        private final String zoneCode;
        private final String blockCode;
        private final int blockPosition;
        private final double drivingFromEntrance;
        private final double walkingToZoneExit;

        public Position(String zoneCode, String blockCode, int blockPosition,
                        double drivingFromEntrance, double walkingToZoneExit) {
            this.zoneCode = zoneCode;
            this.blockCode = blockCode;
            this.blockPosition = blockPosition;
            this.drivingFromEntrance = drivingFromEntrance;
            this.walkingToZoneExit = walkingToZoneExit;
        }

        public String zoneCode() {
            return zoneCode;
        }

        public String blockCode() {
            return blockCode;
        }

        public int blockPosition() {
            return blockPosition;
        }
    }
}
