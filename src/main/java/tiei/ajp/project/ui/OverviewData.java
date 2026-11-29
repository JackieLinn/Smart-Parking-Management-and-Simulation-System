package tiei.ajp.project.ui;

import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.VehicleType;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 把同一次刷新的分配记录与实停记录按车位关联，供首页各层地图共用。 */
record OverviewData(List<Space> spaces, List<ParkingSession> sessions, List<SecurityIncident> incidents, Instant at) {
    enum Status {
        FREE("空闲"), RESERVED("已预留"), OCCUPIED("已停入"), WRONG("错停");

        final String label;
        Status(String label) { this.label = label; }
    }

    /** 同一位置可同时有预约车辆与另一辆错停车辆，实占优先决定地图颜色。 */
    record Space(ParkingSpace spot, String zone, String lane, ParkingSession assigned, ParkingSession actual) {
        Status status() {
            if (actual != null)
                return actual.lastOccupancy().correctlyParked() ? Status.OCCUPIED : Status.WRONG;
            return assigned == null ? Status.FREE : Status.RESERVED;
        }

        boolean inbound() {
            return assigned != null && assigned.status() == ParkingSession.Status.ENTERED;
        }
    }

    static OverviewData read(ParkingDesk desk) {
        List<ParkingSession> sessions = desk.sessions.findAll();
        Map<Long, ParkingSession> reservations = new HashMap<>();
        Map<Long, ParkingSession> occupants = new HashMap<>();
        for (ParkingSession session : sessions) {
            if (session.holdsSpace()) reservations.put(session.spaceId(), session);
            if (session.status() == ParkingSession.Status.PARKED)
                occupants.put(session.lastOccupancy().spaceId(), session);
        }
        List<Space> spaces = desk.spaces.stream().map(spot -> new Space(spot, desk.zone(spot.id()),
                desk.lane(spot.id()), reservations.get(spot.id()), occupants.get(spot.id()))).toList();
        return new OverviewData(spaces, sessions, desk.service.securityIncidents(), desk.now());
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
}
