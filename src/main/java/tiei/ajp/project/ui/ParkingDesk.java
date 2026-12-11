/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import static tiei.ajp.project.ui.UiText.t;

import tiei.ajp.project.model.ParkingAisle;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.repository.ParkingDatabase;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.simulation.ParkingSimulation;
import tiei.ajp.project.simulation.SimulationClock;
import tiei.ajp.project.simulation.TrafficSimulation;
import tiei.ajp.project.simulation.TrafficSettings;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Duration;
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
    final List<ParkingSpace> spaces;
    final List<String> hallCodes;
    final Map<String, List<String>> zoneHalls;
    private final ParkingLayout layout;
    private final Map<Long, ParkingSpace> spacesById;
    private final Map<Long, ParkingAisle> aislesById;
    final SimulationClock simulationClock;
    final ParkingSimulation devices;
    final TrafficRunPanel.RunState trafficState = new TrafficRunPanel.RunState();
    private volatile Clock consoleClock = Clock.systemUTC();
    private volatile TrafficSimulation runningTraffic;
    private volatile boolean startingTraffic;
    private volatile boolean simulationTime;
    private volatile ParkingDatabase.Run savedRun;
    private volatile boolean recoveryRequired;
    private Instant initialReportTime;

    ParkingDesk(ParkingService service, int timeScale) {
        this.service = Objects.requireNonNull(service);
        layout = service.parkingLayout();
        spaces = layout.spaces();
        hallCodes = layout.hallCodes();
        Map<String, List<String>> hallsByZone = new LinkedHashMap<>();
        layout.zones().forEach(zone -> hallsByZone.put(zone.code(), zone.hallCodes()));
        zoneHalls = Collections.unmodifiableMap(hallsByZone);
        spacesById = spaces.stream().collect(Collectors.toUnmodifiableMap(ParkingSpace::id, Function.identity()));
        aislesById = layout.aisles().stream()
                .collect(Collectors.toUnmodifiableMap(ParkingAisle::id, Function.identity()));
        simulationClock = new SimulationClock(Instant.now(), timeScale);
        devices = new ParkingSimulation(layout, service, simulationClock);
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
            var desk = new ParkingDesk(new ParkingService(database), settings.timeScale());
            var previous = database.latestHistoryTime();
            desk.initialReportTime = previous == null ? database.firstFlightDay() : previous;
            if (resumed != null) {
                var states = database.restoreSpaces();
                desk.service.restoreDatabaseState(states);
                desk.devices.restore(states);
                desk.consoleClock = Clock.offset(Clock.systemUTC(), Duration.between(Instant.now(), resumed.at()));
                if ("Automatic traffic".equals(resumed.name())) {
                    desk.savedRun = resumed;
                    desk.service.resumeAutomaticRun();
                }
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
        var traffic = runningTraffic;
        return traffic == null ? consoleClock.instant() : traffic.playbackTime();
    }

    Instant nextTrafficStart() {
        return service.database() == null ? now() : service.database().firstFlightDay();
    }

    Instant initialReportTime() {
        return initialReportTime;
    }

    ParkingDatabase.Run savedRun() {
        return savedRun;
    }

    void clearSavedRun() {
        savedRun = null;
    }

    void close() {
        if (service.database() != null) {
            Thread.startVirtualThread(service.database()::close);
        }
    }

    boolean isTrafficRunning() {
        return startingTraffic || runningTraffic != null;
    }

    boolean allowsManualActions() {
        return !recoveryRequired && !isTrafficRunning() && savedRun == null;
    }

    boolean recoveryRequired() {
        return recoveryRequired;
    }

    void requireRecovery() {
        recoveryRequired = true;
    }

    void prepareTrafficStart() {
        startingTraffic = true;
    }

    boolean usesSimulationTime() {
        return simulationTime;
    }

    void startTraffic(TrafficSimulation traffic) {
        simulationTime = true;
        runningTraffic = traffic;
        startingTraffic = false;
    }

    void finishTraffic() {
        if (runningTraffic != null) {
            Instant lastEvent = runningTraffic.currentTime();
            consoleClock = Clock.offset(Clock.systemUTC(), Duration.between(Instant.now(), lastEvent));
        }
        runningTraffic = null;
        startingTraffic = false;
    }

    void prepareTrafficClock(TrafficSettings settings) {
        simulationClock.setTimeScale(settings.timeScale());
    }

    void setSpaceEnabled(long spaceId, boolean enabled) {
        devices.setSpaceEnabled(spaceId, enabled, now());
    }
}
