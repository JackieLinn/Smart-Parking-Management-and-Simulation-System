/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

import tiei.ajp.project.model.ParkingAisle;
import tiei.ajp.project.application.ParkingReportingService;
import tiei.ajp.project.application.TrafficRunService;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.repository.ParkingDatabase;
import tiei.ajp.project.repository.SimulationStore.Run;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.simulation.ParkingSimulation;
import tiei.ajp.project.simulation.SimulationClock;
import tiei.ajp.project.simulation.TrafficSettings;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Provides the console with layout lookups for the inventory used by its parking service.
 */
public class ParkingDesk {
    final ParkingService service;
    final ParkingReportingService reports;
    final TrafficRunService trafficRuns;
    final List<ParkingSpace> spaces;
    final List<String> hallCodes;
    final Map<String, List<String>> zoneHalls;
    private final ParkingLayout layout;
    final ParkingDatabase database;
    private final Map<Long, ParkingSpace> spacesById;
    private final Map<Long, ParkingAisle> aislesById;
    final ParkingSimulation devices;
    final TrafficRunPanel.RunState trafficState = new TrafficRunPanel.RunState();
    private Instant initialReportTime;

    ParkingDesk(ParkingService service, int timeScale) {
        this(service, timeScale, null);
    }

    private ParkingDesk(ParkingService service, int timeScale, ParkingDatabase database) {
        this.database = database;
        this.service = Objects.requireNonNull(service);
        reports = new ParkingReportingService(service, database == null ? null : database.reports());
        layout = service.parkingLayout();
        spaces = layout.spaces();
        hallCodes = layout.hallCodes();
        Map<String, List<String>> hallsByZone = new LinkedHashMap<>();
        layout.zones().forEach(zone -> hallsByZone.put(zone.code(), zone.hallCodes()));
        zoneHalls = Collections.unmodifiableMap(hallsByZone);
        spacesById = spaces.stream().collect(Collectors.toUnmodifiableMap(ParkingSpace::id, Function.identity()));
        aislesById = layout.aisles().stream()
                .collect(Collectors.toUnmodifiableMap(ParkingAisle::id, Function.identity()));
        var simulationClock = new SimulationClock(Instant.now(), timeScale);
        var timetable = database == null ? null : database.timetable();
        devices = new ParkingSimulation(layout, service, simulationClock, timetable);
        trafficRuns = new TrafficRunService(service, simulationClock, devices, timetable,
                database == null ? null : database.simulations());
    }

    /**
     * Loads the imported airport and restores its last unfinished run.
     *
     * @return the console's view of the configured parking service
     * @throws UncheckedIOException if the layout cannot be loaded
     */
    static ParkingDesk load() {
        TrafficSettings settings = TrafficSettings.loadDefault();
        ParkingDatabase database = null;
        try {
            database = ParkingDatabase.open();
            var resumed = database.resume();
            var desk = new ParkingDesk(new ParkingService(database), settings.timeScale(), database);
            desk.initialReportTime = database.timetable().firstFlightDay();
            if (resumed != null) {
                var states = database.restoreSpaces();
                desk.service.restoreDatabaseState(states);
                desk.devices.restore(states);
                desk.trafficRuns.restore(resumed);
            }
            return desk;
        } catch (IOException error) {
            if (database != null) database.close();
            throw new UncheckedIOException(t("parkingDesk.couldNotLoadTheAirportLayoutFrom") + error.getMessage(), error);
        } catch (RuntimeException error) {
            if (database != null) database.close();
            throw error;
        }
    }

    ParkingSpace space(long spaceId) {
        ParkingSpace result = spacesById.get(spaceId);
        if (result == null) {
            throw new IllegalArgumentException(t("parkingDesk.unknownSpace") + spaceId);
        }
        return result;
    }

    String zone(long spaceId) {
        return layout.positionOf(spaceId).zoneCode();
    }

    String block(long spaceId) {
        return layout.positionOf(spaceId).blockCode();
    }

    String lane(long spaceId) {
        Long aisleId = space(spaceId).aisleId();
        return aislesById.get(aisleId).code();
    }

    Instant now() {
        return trafficRuns.now();
    }

    Instant initialReportTime() {
        return initialReportTime;
    }

    Run savedRun() {
        return trafficRuns.savedRun();
    }

    void close() {
        if (database != null) {
            Thread.startVirtualThread(database::close);
        }
    }

    boolean isTrafficRunning() {
        return trafficRuns.running();
    }

    boolean allowsManualActions() {
        return !recoveryRequired() && !isTrafficRunning() && savedRun() == null;
    }

    boolean recoveryRequired() {
        return trafficRuns.recoveryRequired();
    }

    boolean usesSimulationTime() {
        return trafficRuns.usesSimulationTime();
    }

    void setSpaceEnabled(long spaceId, boolean enabled) {
        devices.setSpaceEnabled(spaceId, enabled, now());
    }
}
