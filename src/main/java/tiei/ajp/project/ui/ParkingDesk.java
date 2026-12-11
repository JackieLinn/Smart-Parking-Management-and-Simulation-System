/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import tiei.ajp.project.model.ParkingAisle;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.repository.InMemorySecurityIncidentRepository;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.simulation.ParkingSimulation;
import tiei.ajp.project.simulation.SimulationClock;
import tiei.ajp.project.simulation.TrafficSimulation;
import tiei.ajp.project.simulation.TrafficSettings;
import tiei.ajp.project.utils.ParkingLayoutLoader;
import tiei.ajp.project.utils.ParkingPricingLoader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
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
    private Clock consoleClock = Clock.systemUTC();
    private TrafficSimulation runningTraffic;
    private boolean simulationTime;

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
     * Starts the service with the configured layout resource or the external file override.
     *
     * @return the console's view of the configured parking service
     * @throws UncheckedIOException if the layout cannot be loaded
     */
    static ParkingDesk load() {
        return load(TrafficSettings.loadDefault(), System.getProperty("parking.layout"));
    }

    static ParkingDesk load(TrafficSettings trafficSettings, String override) {
        try {
            ParkingLayout layout;
            if (override != null) {
                layout = ParkingLayoutLoader.load(Path.of(override));
            } else if (trafficSettings.layoutResource().isEmpty()) {
                layout = ParkingLayoutLoader.loadDefault();
            } else {
                layout = ParkingLayoutLoader.loadResource(trafficSettings.layoutResource());
            }
            List<PatrolOfficer> officers = java.util.stream.LongStream.rangeClosed(1, trafficSettings.patrolOfficerCount())
                    .mapToObj(id -> new PatrolOfficer(id, "P%02d".formatted(id), "Patrol officer " + id))
                    .toList();
            ParkingService service = new ParkingService(layout, new InMemoryParkingSessionRepository(),
                    new InMemorySecurityIncidentRepository(), officers,
                    Duration.ofMinutes(3), ParkingPricingLoader.loadDefault());
            return new ParkingDesk(service, trafficSettings.timeScale());
        } catch (IOException error) {
            throw new UncheckedIOException("无法加载停车布局：" + error.getMessage(), error);
        }
    }

    ParkingSpace space(long spaceId) {
        ParkingSpace result = spacesById.get(spaceId);
        if (result == null) {
            throw new IllegalArgumentException("未知车位：" + spaceId);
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
        return runningTraffic == null ? consoleClock.instant() : runningTraffic.playbackTime();
    }

    boolean isTrafficRunning() {
        return runningTraffic != null;
    }

    boolean usesSimulationTime() {
        return simulationTime;
    }

    void startTraffic(TrafficSimulation traffic) {
        runningTraffic = traffic;
        simulationTime = true;
    }

    void finishTraffic() {
        Instant lastEvent = runningTraffic.currentTime();
        consoleClock = Clock.offset(Clock.systemUTC(), Duration.between(Instant.now(), lastEvent));
        runningTraffic = null;
    }

    void prepareTrafficClock(TrafficSettings settings) {
        simulationClock.setTimeScale(settings.timeScale());
    }

    void setSpaceEnabled(long spaceId, boolean enabled) {
        devices.setSpaceEnabled(spaceId, enabled, now());
    }
}
