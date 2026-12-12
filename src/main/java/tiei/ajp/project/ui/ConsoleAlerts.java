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
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.ZoneOccupancyAlert;

import static tiei.ajp.project.ui.UiText.t;

/**
 * Captures the same alerts for navigation, the overview, and the security queue.
 */
public class ConsoleAlerts {
    public enum Type {
        WRONG_PARKING("wrongParking"), OCCUPANCY_WARNING("occupancyWarning"), ALLOCATION_PAUSE("allocationPause"),
        DEVICE_FAULT("deviceFault"), ENTRY_TIMEOUT("entryTimeout"), EXIT_TIMEOUT("exitTimeout");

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
                      SpaceDevice.Component component) {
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

    static ConsoleAlerts read(ParkingDesk desk) {
        Map<Long, String> plates = new HashMap<>();
        return capture(desk.service.securityIncidents(), desk.service.zoneOccupancyAlerts(),
                desk.service.zoneAllocationPauses(), desk.devices.alerts(), space -> desk.space(space).code(),
                session -> plates.computeIfAbsent(session, id -> desk.service.findSession(id).plate()));
    }

    static ConsoleAlerts capture(List<SecurityIncident> incidents, List<ZoneOccupancyAlert> warnings,
                                 List<ZoneOccupancyAlert> pauses, List<DeviceAlert> devices,
                                 LongFunction<String> spaceCode, LongFunction<String> plate) {
        List<Row> rows = new ArrayList<>();
        for (var incident : incidents) {
            var saved = incident.snapshot();
            rows.add(new Row(new Key(Type.WRONG_PARKING, saved.id()), saved.detectedAt(), saved.closedAt(),
                    saved.requiresAttention(), spaceCode.apply(saved.lastWrongSpaceId()), plate.apply(saved.sessionId()),
                    saved, null, null));
        }
        addThresholds(rows, Type.OCCUPANCY_WARNING, warnings);
        addThresholds(rows, Type.ALLOCATION_PAUSE, pauses);
        int sequence = 0;
        for (var alert : devices) {
            Type type = switch (alert.type()) {
                case DEVICE_FAULT -> Type.DEVICE_FAULT;
                case ENTRY_TRAVEL_TIMEOUT -> Type.ENTRY_TIMEOUT;
                case EXIT_TRAVEL_TIMEOUT -> Type.EXIT_TIMEOUT;
            };
            Instant resolvedAt = alert.resolvedAt();
            rows.add(new Row(new Key(type, sequence++), alert.detectedAt(), resolvedAt, resolvedAt == null,
                    spaceCode.apply(alert.spaceId()), alert.sessionId() == null ? null : plate.apply(alert.sessionId()),
                    null, null, alert.component()));
        }
        return new ConsoleAlerts(rows);
    }

    private static void addThresholds(List<Row> rows, Type type, List<ZoneOccupancyAlert> alerts) {
        int sequence = 0;
        for (var alert : alerts) {
            rows.add(new Row(new Key(type, sequence++), alert.detectedAt(), alert.resolvedAt(), alert.active(),
                    alert.zoneCode(), null, null, alert, null));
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
