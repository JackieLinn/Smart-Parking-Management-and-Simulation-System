/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.model.ZoneOccupancy;
import tiei.ajp.project.model.ZoneOccupancyAlert;
import tiei.ajp.project.device.DeviceAlert;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Associates reservations and actual occupancies with spaces for all map levels in a single refresh.
 */
public class OverviewData {
    private final List<Space> spaces;
    private final List<Overview.Movement> movements;
    private final List<SecurityIncident> incidents;
    private final List<ZoneOccupancy> zoneOccupancy;
    private final List<ZoneOccupancyAlert> zoneAlerts;
    private final List<ZoneOccupancyAlert> allocationPauses;
    private final List<DeviceAlert> deviceAlerts;
    private final Instant at;

    OverviewData(List<Space> spaces, List<Overview.Movement> movements, List<SecurityIncident> incidents,
                 List<ZoneOccupancy> zoneOccupancy, List<ZoneOccupancyAlert> zoneAlerts,
                 List<ZoneOccupancyAlert> allocationPauses, List<DeviceAlert> deviceAlerts, Instant at) {
        this.spaces = spaces;
        this.movements = movements;
        this.incidents = incidents;
        this.zoneOccupancy = zoneOccupancy;
        this.zoneAlerts = zoneAlerts;
        this.allocationPauses = allocationPauses;
        this.deviceAlerts = deviceAlerts;
        this.at = at;
    }

    List<Space> spaces() {
        return spaces;
    }

    List<Overview.Movement> movements() {
        return movements;
    }

    List<SecurityIncident> incidents() {
        return incidents;
    }

    List<ZoneOccupancy> zoneOccupancy() {
        return zoneOccupancy;
    }

    List<ZoneOccupancyAlert> zoneAlerts() {
        return zoneAlerts;
    }

    List<ZoneOccupancyAlert> allocationPauses() {
        return allocationPauses;
    }

    List<DeviceAlert> deviceAlerts() {
        return deviceAlerts;
    }

    Instant at() {
        return at;
    }

    enum Status {
        FREE("overviewData.available"), RESERVED("overviewData.reserved"), OCCUPIED("overviewData.parked"),
        WRONG("overviewData.wrongSpace"), OVERSTAY("overviewData.overstay"), DISABLED("overviewData.disabled");

        private final String key;

        Status(String key) {
            this.key = key;
        }

        String label() {
            return t(key);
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
        private final boolean disabled;

        Space(ParkingSpace spot, String zone, String lane, ParkingSession assigned, ParkingSession actual,
              boolean disabled) {
            this.spot = spot;
            this.zone = zone;
            this.lane = lane;
            this.assigned = assigned;
            this.actual = actual;
            this.disabled = disabled;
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

        boolean disabled() {
            return disabled;
        }

        Status status() {
            if (actual != null) {
                if (!actual.lastOccupancy().correctlyParked()) return Status.WRONG;
                return actual.overstayPenalty() == null ? Status.OCCUPIED : Status.OVERSTAY;
            }
            if (disabled) return Status.DISABLED;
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
                    && Objects.equals(lane, that.lane) && disabled == that.disabled && Objects.equals(assigned, that.assigned)
                    && Objects.equals(actual, that.actual);
        }

        @Override
        public int hashCode() {
            return Objects.hash(spot, zone, lane, assigned, actual, disabled);
        }

        @Override
        public String toString() {
            return "Space[spot=" + spot + ", zone=" + zone + ", lane=" + lane + ", assigned=" + assigned
                    + ", actual=" + actual + ", disabled=" + disabled + "]";
        }
    }

    static OverviewData read(ParkingDesk desk) {
        List<ParkingSession> sessions = desk.service.parkingSessions();
        return from(desk, sessions, desk.service.unavailableSpaceIds(), desk.service.securityIncidents(),
                desk.service.zoneOccupancy(), desk.service.zoneOccupancyAlerts(), desk.service.zoneAllocationPauses(),
                desk.devices.alerts(), desk.now());
    }

    static OverviewData from(ParkingDesk desk, List<ParkingSession> sessions, Set<Long> unavailable,
                             List<SecurityIncident> incidents, List<ZoneOccupancy> occupancy,
                             List<ZoneOccupancyAlert> warnings, List<ZoneOccupancyAlert> pauses,
                             List<DeviceAlert> deviceAlerts, Instant at) {
        Map<Long, ParkingSession> reservations = new HashMap<>();
        Map<Long, ParkingSession> occupants = new HashMap<>();
        for (ParkingSession session : sessions) {
            if (session.holdsSpace()) reservations.put(session.spaceId(), session);
            if (session.status() == ParkingSession.Status.PARKED)
                occupants.put(session.lastOccupancy().spaceId(), session);
        }
        List<Space> spaces = desk.spaces.stream().map(spot -> new Space(spot, desk.zone(spot.id()),
                desk.lane(spot.id()), reservations.get(spot.id()), occupants.get(spot.id()),
                unavailable.contains(spot.id()))).toList();
        return new OverviewData(spaces, Overview.recentMovements(desk, sessions), incidents, occupancy,
                warnings, pauses, deviceAlerts, at);
    }

    static String category(ParkingSpace space) {
        return switch (space.category()) {
            case GENERAL_USE -> space.vehicleType() == VehicleType.MOTORCYCLE ? t("overviewData.motorcycle") : t("overviewData.car");
            case AIRPORT_EMPLOYEE -> t("overviewData.airportEmployee");
            case AIRLINE_STAFF -> t("overviewData.airlineStaff");
            case COMMERCIAL -> t("overviewData.commercialVehicle");
            case LONG_TERM -> t("overviewData.longStay");
        };
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof OverviewData that)) return false;
        return Objects.equals(spaces, that.spaces) && Objects.equals(movements, that.movements)
                && Objects.equals(incidents, that.incidents) && Objects.equals(zoneOccupancy, that.zoneOccupancy)
                && Objects.equals(zoneAlerts, that.zoneAlerts) && Objects.equals(allocationPauses, that.allocationPauses)
                && Objects.equals(deviceAlerts, that.deviceAlerts)
                && Objects.equals(at, that.at);
    }

    @Override
    public int hashCode() {
        return Objects.hash(spaces, movements, incidents, zoneOccupancy, zoneAlerts, allocationPauses, deviceAlerts, at);
    }

    @Override
    public String toString() {
        return "OverviewData[spaces=" + spaces + ", movements=" + movements + ", incidents=" + incidents
                + ", zoneOccupancy=" + zoneOccupancy + ", zoneAlerts=" + zoneAlerts
                + ", deviceAlerts=" + deviceAlerts + ", at=" + at + "]";
    }
}
