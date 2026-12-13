/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Static parking inventory and estimated distances for one configured airport.
 */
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

    /**
     * Identifies the configured airport.
     *
     * @return the airport code
     */
    public String airportCode() {
        return airportCode;
    }

    /**
     * Provides the airport's display name.
     *
     * @return the configured airport name
     */
    public String airportName() {
        return airportName;
    }

    /**
     * Lists the configured halls in map order.
     *
     * @return the ordered hall codes
     */
    public List<String> hallCodes() {
        return List.copyOf(hallIds.keySet());
    }

    /**
     * Provides the hall identifiers indexed by code.
     *
     * @return an unmodifiable map of hall codes to IDs
     */
    public Map<String, Long> hallIds() {
        return hallIds;
    }

    /**
     * Provides the configured gates indexed by code.
     *
     * @return an unmodifiable map of gate codes to gate data
     */
    public Map<String, Gate> gates() {
        return gates;
    }

    /**
     * Lists the configured parking zones in map order.
     *
     * @return the unmodifiable zone list
     */
    public List<ParkingZone> zones() {
        return zones;
    }

    /**
     * Lists the aisles generated from the zone blocks.
     *
     * @return the unmodifiable aisle list
     */
    public List<ParkingAisle> aisles() {
        return aisles;
    }

    /**
     * Lists all generated parking spaces.
     *
     * @return the unmodifiable space inventory
     */
    public List<ParkingSpace> spaces() {
        return spaces;
    }

    /**
     * Looks up a zone's width, including its side roads.
     *
     * @param zoneCode the configured zone code
     * @return the zone width in meters
     */
    public double zoneWidthMeters(String zoneCode) {
        return requireZone(zoneCode).width;
    }

    /**
     * Looks up a zone's depth, including roads between block rows.
     *
     * @param zoneCode the configured zone code
     * @return the zone depth in meters
     */
    public double zoneDepthMeters(String zoneCode) {
        return requireZone(zoneCode).depth;
    }

    /**
     * Estimates the route from the gate along the main road to the zone's vehicle entrance.
     *
     * @param gateCode the configured gate code
     * @param zoneCode the configured zone code
     * @return the estimated driving distance in meters
     */
    public double drivingDistanceToZoneMeters(String gateCode, String zoneCode) {
        Gate gate = gates.get(gateCode);
        if (gate == null) {
            throw new IllegalArgumentException("Unknown gate: " + gateCode);
        }
        ZoneGeometry zone = requireZone(zoneCode);
        return gate.distanceToJunction + Math.abs(requireZone(gate.nearZone).centerX - zone.centerX)
                + junctionToZoneEntrance + zone.entranceSetback;
    }

    /**
     * Estimates the route from the gate to the space via the nearer aisle approach by road distance.
     *
     * @param gateCode the configured gate code
     * @param spaceId  the parking space ID
     * @return the estimated driving distance in meters
     */
    public double drivingDistanceToSpaceMeters(String gateCode, long spaceId) {
        Position position = positionOf(spaceId);
        return drivingDistanceToZoneMeters(gateCode, position.zoneCode) + position.drivingFromEntrance;
    }

    /**
     * Builds a route using the same road and aisle approach as the driving estimate.
     *
     * @param gateCode the configured gate code
     * @param spaceId the parking space identifier
     * @return the entrance-to-space route, or {@code null} if the gate or approach geometry is unavailable
     */
    public DrivingRoute drivingRoute(String gateCode, long spaceId) {
        Position position = positionOf(spaceId);
        Approach approach = position.approach;
        Gate gate = gates.get(gateCode);
        if (gate == null || approach == null) return null;

        ZoneGeometry origin = requireZone(gate.nearZone);
        ZoneGeometry zone = requireZone(position.zoneCode);
        double mainRoad = zone.depth + zone.entranceSetback + junctionToZoneEntrance;
        double zoneEntrance = zone.width / 2;
        RoutePoint gatePoint = switch (gate.side) {
            case "west" -> new RoutePoint(origin.centerX - gate.distanceToJunction, mainRoad);
            case "east" -> new RoutePoint(origin.centerX + gate.distanceToJunction, mainRoad);
            default -> new RoutePoint(origin.centerX, mainRoad + gate.distanceToJunction);
        };
        List<RoutePoint> access = List.of(gatePoint, new RoutePoint(origin.centerX, mainRoad),
                new RoutePoint(zone.centerX, mainRoad), new RoutePoint(zone.centerX, zone.depth));
        List<RoutePoint> insideZone = List.of(new RoutePoint(zoneEntrance, zone.depth),
                new RoutePoint(zoneEntrance, approach.turnY), new RoutePoint(approach.roadX, approach.turnY),
                new RoutePoint(approach.roadX, approach.aisleY), new RoutePoint(approach.spaceX, approach.aisleY));
        return new DrivingRoute(gateCode, position.zoneCode, approach.block, approach.row, approach.column,
                approach.fromWest, access, insideZone, drivingDistanceToSpaceMeters(gateCode, spaceId));
    }

    public Map<String, BlockGeometry> blocksInZone(String zoneCode) {
        Map<String, BlockGeometry> blocks = new LinkedHashMap<>();
        for (Position position : positions.values()) {
            if (position.zoneCode.equals(zoneCode) && position.approach != null) {
                blocks.putIfAbsent(position.blockCode, position.approach.block);
            }
        }
        return Collections.unmodifiableMap(blocks);
    }

    public double zoneCenterMeters(String zoneCode) {
        return requireZone(zoneCode).centerX;
    }

    public record RoutePoint(double x, double y) {}

    public record BlockGeometry(String code, double west, double north, double width, double depth,
                                int aisles, int spacesPerRow) {}

    public record Approach(BlockGeometry block, int row, int column, boolean fromWest, double roadX,
                           double turnY, double aisleY, double spaceX) {}

    public record DrivingRoute(String gateCode, String zoneCode, BlockGeometry block, int row, int column,
                               boolean fromWest, List<RoutePoint> access, List<RoutePoint> insideZone,
                               double distanceMeters) {}

    /**
     * Estimates the shortest walk along the rear walkway to a zone serving the hall and then to its elevator.
     *
     * @param zoneCode the configured zone code
     * @param hallCode the destination hall code
     * @return the estimated walking distance in meters
     */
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

    /**
     * Estimates the walk from a space through the block exit and rear walkway to the hall elevator.
     *
     * @param spaceId  the parking space ID
     * @param hallCode the destination hall code
     * @return the estimated walking distance in meters
     */
    public double walkingDistanceToHallMeters(long spaceId, String hallCode) {
        Position position = positionOf(spaceId);
        return position.walkingToZoneExit + walkingDistanceFromZoneExitMeters(position.zoneCode, hallCode);
    }

    /**
     * Looks up the derived geometry of a configured zone.
     *
     * @param zoneCode the configured zone code
     * @return the matching zone geometry
     */
    private ZoneGeometry requireZone(String zoneCode) {
        ZoneGeometry zone = geometry.get(zoneCode);
        if (zone == null) {
            throw new IllegalArgumentException("Unknown zone: " + zoneCode);
        }
        return zone;
    }

    /**
     * Looks up the generated position of a parking space.
     *
     * @param spaceId the parking space ID
     * @return the space's zone, block, and position information
     */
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

        /**
         * Identifies this gate within the configured layout.
         *
         * @return the gate ID
         */
        public long id() {
            return id;
        }

        /**
         * Describes the gate's position relative to the zones.
         *
         * @return the configured side, such as west, front, or east
         */
        public String side() {
            return side;
        }

        /**
         * Identifies the zone whose main-road junction serves this gate.
         *
         * @return the connected zone code
         */
        public String nearZone() {
            return nearZone;
        }

        /**
         * Provides the length of the gate's connection to the main road.
         *
         * @return the connection distance in meters
         */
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
        private final Approach approach;

        public Position(String zoneCode, String blockCode, int blockPosition,
                        double drivingFromEntrance, double walkingToZoneExit) {
            this(zoneCode, blockCode, blockPosition, drivingFromEntrance, walkingToZoneExit, null);
        }

        public Position(String zoneCode, String blockCode, int blockPosition,
                        double drivingFromEntrance, double walkingToZoneExit, Approach approach) {
            this.zoneCode = zoneCode;
            this.blockCode = blockCode;
            this.blockPosition = blockPosition;
            this.drivingFromEntrance = drivingFromEntrance;
            this.walkingToZoneExit = walkingToZoneExit;
            this.approach = approach;
        }

        /**
         * Identifies the zone containing the space.
         *
         * @return the zone code
         */
        public String zoneCode() {
            return zoneCode;
        }

        /**
         * Identifies the block containing the space.
         *
         * @return the block code
         */
        public String blockCode() {
            return blockCode;
        }

        /**
         * Locates the space within its block's numbering sequence.
         *
         * @return the one-based position in the block
         */
        public int blockPosition() {
            return blockPosition;
        }
    }
}
