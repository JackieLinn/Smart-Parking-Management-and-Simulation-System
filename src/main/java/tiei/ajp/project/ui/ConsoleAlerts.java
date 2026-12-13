/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;

import tiei.ajp.project.device.DeviceAlert;
import tiei.ajp.project.device.SpaceDevice;
import tiei.ajp.project.model.PatrolAlert;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.ZoneOccupancyAlert;

import static tiei.ajp.project.ui.UiText.t;

/**
 * Captures the same alerts for navigation, the overview, and the security queue.
 */
public class ConsoleAlerts {
    public enum Type {
        WRONG_PARKING("wrongParking"), OCCUPANCY_WARNING("occupancyWarning"), ALLOCATION_PAUSE("allocationPause"),
        DEVICE_FAULT("deviceFault"), ENTRY_TIMEOUT("entryTimeout"), EXIT_TIMEOUT("exitTimeout"),
        PARKING_OVERSTAY("parkingOverstay");

        private final String label;

        Type(String label) {
            this.label = label;
        }

        String label() {
            return t("overview.alertCount." + label);
        }
    }

    public record Key(Type type, long sequence) {
    }

    public record Row(Key key, Instant detectedAt, Instant resolvedAt, boolean active, String location,
                      String plate, SecurityIncident incident, ZoneOccupancyAlert threshold,
                      SpaceDevice.Component component, PatrolAlert patrol) {
        Type type() {
            return key.type();
        }

        String status() {
            return incident == null ? t(active ? "overview.active" : "overview.cleared") : UiText.incident(incident.status());
        }
    }

    private final List<Row> rows;
    private final Map<Type, Integer> counts = new EnumMap<>(Type.class);
    private final int pending;

    private ConsoleAlerts(List<Row> rows) {
        this.rows = rows.stream().sorted(Comparator.comparing(Row::detectedAt)
                .thenComparingLong(row -> row.key().sequence()).reversed()).toList();
        int active = 0;
        for (Row row : rows) {
            if (row.active()) {
                counts.merge(row.type(), 1, Integer::sum);
                active++;
            }
        }
        pending = active;
    }

    /**
     * Captures the alerts shared by the overview, the navigation badge and the security page.
     *
     * @param desk the console's parking service and device view
     * @return the consolidated alert rows and active counts
     */
    static ConsoleAlerts read(ParkingDesk desk) {
        Map<Long, String> plates = new HashMap<>();
        return capture(desk.service.securityIncidents(), desk.service.zoneOccupancyAlerts(),
                desk.service.zoneAllocationPauses(), desk.devices.alerts(), desk.service.patrolAlerts(),
                space -> desk.space(space).code(),
                session -> plates.computeIfAbsent(session, id -> desk.service.findSession(id).plate()));
    }

    /**
     * Combines incident, occupancy and device records into the same alert view used for rows and totals.
     *
     * @param incidents the wrong-parking incidents for the run
     * @param warnings the occupancy warning periods
     * @param pauses the allocation pause periods
     * @param devices the device faults and travel-timeout alerts
     * @param patrolAlerts the alerts that have been sent to patrol staff
     * @param spaceCode maps a space ID to its display code
     * @param plate maps a session ID to its vehicle registration plate
     * @return the shared alert snapshot
     */
    static ConsoleAlerts capture(List<SecurityIncident> incidents, List<ZoneOccupancyAlert> warnings,
                                 List<ZoneOccupancyAlert> pauses, List<DeviceAlert> devices,
                                 List<PatrolAlert> patrolAlerts,
                                 LongFunction<String> spaceCode, LongFunction<String> plate) {
        List<Row> rows = new ArrayList<>();
        Map<PatrolAlert.Key, PatrolAlert> patrol = new HashMap<>();
        for (var alert : patrolAlerts) patrol.put(alert.key(), alert);
        for (var incident : incidents) {
            var saved = incident.snapshot();
            rows.add(new Row(new Key(Type.WRONG_PARKING, saved.id()), saved.detectedAt(), saved.closedAt(),
                    saved.requiresAttention(), spaceCode.apply(saved.lastWrongSpaceId()), plate.apply(saved.sessionId()),
                    saved, null, null, null));
        }
        addThresholds(rows, Type.OCCUPANCY_WARNING, warnings, patrol);
        addThresholds(rows, Type.ALLOCATION_PAUSE, pauses, Map.of());
        int sequence = 0;
        for (var alert : devices) {
            Type type = switch (alert.type()) {
                case DEVICE_FAULT -> Type.DEVICE_FAULT;
                case ENTRY_TRAVEL_TIMEOUT -> Type.ENTRY_TIMEOUT;
                case EXIT_TRAVEL_TIMEOUT -> Type.EXIT_TIMEOUT;
            };
            Instant resolvedAt = alert.resolvedAt();
            var patrolKey = alert.patrolKey();
            rows.add(new Row(new Key(type, sequence++), alert.detectedAt(), resolvedAt, resolvedAt == null,
                    spaceCode.apply(alert.spaceId()), alert.sessionId() == null ? null : plate.apply(alert.sessionId()),
                    null, null, alert.component(), patrolKey == null ? null : patrol.get(patrolKey)));
        }
        sequence = 0;
        for (var alert : patrolAlerts) {
            var key = alert.key();
            if (key.type() == PatrolAlert.Type.PARKING_OVERSTAY) {
                rows.add(new Row(new Key(Type.PARKING_OVERSTAY, sequence++), key.notifiedAt(), alert.clearedAt(),
                        alert.clearedAt() == null, spaceCode.apply(key.spaceId()), plate.apply(key.sessionId()),
                        null, null, null, alert));
            }
        }
        return new ConsoleAlerts(rows);
    }

    private static void addThresholds(List<Row> rows, Type type, List<ZoneOccupancyAlert> alerts,
                                      Map<PatrolAlert.Key, PatrolAlert> patrol) {
        int sequence = 0;
        for (var alert : alerts) {
            rows.add(new Row(new Key(type, sequence++), alert.detectedAt(), alert.resolvedAt(), alert.active(),
                    alert.zoneCode(), null, null, alert, null, patrol.get(PatrolAlert.Key.occupancy(alert))));
        }
    }

    List<Row> rows() {
        return rows;
    }

    int count(Type type) {
        return counts.getOrDefault(type, 0);
    }

    int pending() {
        return pending;
    }
}
