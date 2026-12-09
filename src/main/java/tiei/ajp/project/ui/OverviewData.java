/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.model.ZoneOccupancy;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Associates reservations and actual occupancies with spaces for all map levels in a single refresh.
 */
public class OverviewData {
    private final List<Space> spaces;
    private final List<ParkingSession> sessions;
    private final List<SecurityIncident> incidents;
    private final List<ZoneOccupancy> zoneOccupancy;
    private final Instant at;

    OverviewData(List<Space> spaces, List<ParkingSession> sessions, List<SecurityIncident> incidents,
                 List<ZoneOccupancy> zoneOccupancy, Instant at) {
        this.spaces = spaces;
        this.sessions = sessions;
        this.incidents = incidents;
        this.zoneOccupancy = zoneOccupancy;
        this.at = at;
    }

    List<Space> spaces() {
        return spaces;
    }

    List<ParkingSession> sessions() {
        return sessions;
    }

    List<SecurityIncident> incidents() {
        return incidents;
    }

    List<ZoneOccupancy> zoneOccupancy() {
        return zoneOccupancy;
    }

    Instant at() {
        return at;
    }

    enum Status {
        FREE("空闲"), RESERVED("已预留"), OCCUPIED("已停入"), WRONG("错停");

        final String label;

        Status(String label) {
            this.label = label;
        }
    }

    /**
     * Keeps both the reservation and the actual vehicle when another vehicle has parked in the reserved space.
     * Actual occupancy determines the map color.
     */
    public static class Space {
        private final ParkingSpace spot;
        private final String zone;
        private final String lane;
        private final ParkingSession assigned;
        private final ParkingSession actual;

        Space(ParkingSpace spot, String zone, String lane, ParkingSession assigned, ParkingSession actual) {
            this.spot = spot;
            this.zone = zone;
            this.lane = lane;
            this.assigned = assigned;
            this.actual = actual;
        }

        ParkingSpace spot() {
            return spot;
        }

        String zone() {
            return zone;
        }

        String lane() {
            return lane;
        }

        ParkingSession assigned() {
            return assigned;
        }

        ParkingSession actual() {
            return actual;
        }

        Status status() {
            if (actual != null)
                return actual.lastOccupancy().correctlyParked() ? Status.OCCUPIED : Status.WRONG;
            return assigned == null ? Status.FREE : Status.RESERVED;
        }

        boolean inbound() {
            return assigned != null && assigned.status() == ParkingSession.Status.ENTERED;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Space that)) return false;
            return Objects.equals(spot, that.spot) && Objects.equals(zone, that.zone)
                    && Objects.equals(lane, that.lane) && Objects.equals(assigned, that.assigned)
                    && Objects.equals(actual, that.actual);
        }

        @Override
        public int hashCode() {
            return Objects.hash(spot, zone, lane, assigned, actual);
        }

        @Override
        public String toString() {
            return "Space[spot=" + spot + ", zone=" + zone + ", lane=" + lane + ", assigned=" + assigned
                    + ", actual=" + actual + "]";
        }
    }

    static OverviewData read(ParkingDesk desk) {
        List<ParkingSession> sessions = desk.service.parkingSessions();
        Map<Long, ParkingSession> reservations = new HashMap<>();
        Map<Long, ParkingSession> occupants = new HashMap<>();
        for (ParkingSession session : sessions) {
            if (session.holdsSpace()) reservations.put(session.spaceId(), session);
            if (session.status() == ParkingSession.Status.PARKED)
                occupants.put(session.lastOccupancy().spaceId(), session);
        }
        List<Space> spaces = desk.spaces.stream().map(spot -> new Space(spot, desk.zone(spot.id()),
                desk.lane(spot.id()), reservations.get(spot.id()), occupants.get(spot.id()))).toList();
        return new OverviewData(spaces, sessions, desk.service.securityIncidents(),
                desk.service.zoneOccupancy(), desk.now());
    }

    static String category(ParkingSpace space) {
        return switch (space.category()) {
            case GENERAL_USE -> space.vehicleType() == VehicleType.MOTORCYCLE ? "摩托车" : "普通汽车";
            case AIRPORT_EMPLOYEE -> "机场员工";
            case AIRLINE_STAFF -> "航司人员";
            case COMMERCIAL -> "商用车辆";
            case LONG_TERM -> "长期停车";
        };
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof OverviewData that)) return false;
        return Objects.equals(spaces, that.spaces) && Objects.equals(sessions, that.sessions)
                && Objects.equals(incidents, that.incidents) && Objects.equals(zoneOccupancy, that.zoneOccupancy)
                && Objects.equals(at, that.at);
    }

    @Override
    public int hashCode() {
        return Objects.hash(spaces, sessions, incidents, zoneOccupancy, at);
    }

    @Override
    public String toString() {
        return "OverviewData[spaces=" + spaces + ", sessions=" + sessions + ", incidents=" + incidents
                + ", zoneOccupancy=" + zoneOccupancy + ", at=" + at + "]";
    }
}
