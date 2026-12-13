/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ObjIntConsumer;

import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ZoneOccupancy;
import tiei.ajp.project.model.ZoneOccupancyAlert;

/**
 * Tracks the occupied count and the 80% and 90% alert histories for each zone.
 */
public class ZoneOccupancyMonitor {
    private final ParkingLayout layout;
    private final Map<String, Integer> zoneCapacities;
    private final Map<String, Integer> occupiedByZone = new HashMap<>();
    private final List<ZoneOccupancyAlert> zoneAlerts = new ArrayList<>();
    private final Map<String, Integer> activeZoneAlerts = new HashMap<>();
    private final List<ZoneOccupancyAlert> zoneAllocationPauses = new ArrayList<>();
    private final Map<String, Integer> activeZoneAllocationPauses = new HashMap<>();

    ZoneOccupancyMonitor(ParkingLayout layout) {
        this.layout = layout;
        zoneCapacities = configuredZoneCapacities(layout);
    }

    void change(long spaceId, int delta) {
        if (layout != null) occupiedByZone.merge(layout.positionOf(spaceId).zoneCode(), delta, Integer::sum);
    }

    List<ZoneOccupancyAlert> warnings() {
        return List.copyOf(zoneAlerts);
    }

    List<ZoneOccupancyAlert> allocationPauses() {
        return List.copyOf(zoneAllocationPauses);
    }

    void restore(List<ZoneOccupancyAlert> warnings, List<ZoneOccupancyAlert> pauses) {
        restore(warnings, zoneAlerts, activeZoneAlerts);
        restore(pauses, zoneAllocationPauses, activeZoneAllocationPauses);
    }

    private void restore(List<ZoneOccupancyAlert> alerts, List<ZoneOccupancyAlert> history,
                         Map<String, Integer> active) {
        for (var alert : alerts) {
            if (alert.active()) active.put(alert.zoneCode(), history.size());
            history.add(alert);
        }
    }

    void clear() {
        occupiedByZone.clear();
        zoneAlerts.clear();
        zoneAllocationPauses.clear();
        activeZoneAlerts.clear();
        activeZoneAllocationPauses.clear();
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

    Map<String, ZoneOccupancy> readings() {
        Map<String, ZoneOccupancy> result = new LinkedHashMap<>();
        zoneCapacities.forEach((zoneCode, capacity) -> result.put(zoneCode,
                new ZoneOccupancy(zoneCode, occupiedByZone.getOrDefault(zoneCode, 0), capacity)));
        return result;
    }

    /**
     * Updates each zone's warning and allocation-pause histories and reports threshold transitions to the supplied callback.
     *
     * @param at the time at which occupancy changed
     * @param saveAlert the callback receiving an alert transition and its threshold
     */
    void updateAlerts(Instant at, ObjIntConsumer<ZoneOccupancyAlert> saveAlert) {
        Map<String, ZoneOccupancy> occupancy = readings();
        occupancy.forEach((zoneCode, status) -> {
            updateThreshold(status, at, status.warningActive(), zoneAlerts, activeZoneAlerts, 80, saveAlert);
            updateThreshold(status, at, status.allocationPaused(), zoneAllocationPauses, activeZoneAllocationPauses, 90, saveAlert);
        });
    }

    private void updateThreshold(ZoneOccupancy zone, Instant at, boolean active,
                                 List<ZoneOccupancyAlert> history, Map<String, Integer> activeAlerts, int threshold,
                                 ObjIntConsumer<ZoneOccupancyAlert> saveAlert) {
        String zoneCode = zone.zoneCode();
        Integer index = activeAlerts.get(zoneCode);
        if (active && index == null) {
            activeAlerts.put(zoneCode, history.size());
            history.add(new ZoneOccupancyAlert(zoneCode, zone.occupiedSpaces(), zone.capacity(), at, null, history.size()));
            if (saveAlert != null) saveAlert.accept(history.getLast(), threshold);
        } else if (!active && index != null) {
            history.set(index, history.get(index).resolve(at));
            if (saveAlert != null) saveAlert.accept(history.get(index), threshold);
            activeAlerts.remove(zoneCode);
        }
    }
}
