/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import tiei.ajp.project.device.DeviceAlert;
import tiei.ajp.project.device.ParkingDeviceController;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.repository.FlightSchedule;
import tiei.ajp.project.repository.ParkingStore.SpaceState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.time.Instant;

/**
 * Connects simulated drivers to the parking backend for one airport.
 * A scenario sends observations in order and calls the deadline checks after observations for a time step.
 */
public class ParkingSimulation implements TrafficDevices {
    private final SimulationClock clock;
    private final ParkingService parking;
    private final ParkingDeviceController devices;
    private final Map<String, SimulatedEntryGate> entrances = new HashMap<>();
    private final Map<String, SimulatedExitGate> exits = new HashMap<>();
    private final Map<Long, SimulatedSpaceUnit> spaces = new HashMap<>();

    public ParkingSimulation(ParkingLayout layout, ParkingService parking, SimulationClock clock) {
        this(layout, parking, clock, null);
    }

    public ParkingSimulation(ParkingLayout layout, ParkingService parking, SimulationClock clock,
                             FlightSchedule timetable) {
        this(layout, parking, clock, Map.of(), Map.of(), Map.of(), Map.of(), timetable);
    }

    /**
     * Connects the airport devices and supplies the sample data read at entrance terminals.
     * Flight, airline and badge maps use uppercase codes, with hall codes as destination values.
     *
     * @param layout the configured airport parking layout
     * @param parking the parking service that processes device observations
     * @param clock the clock supplying simulation timestamps
     * @param departures the departure flight-to-hall directory
     * @param arrivals the arrival flight-to-hall directory
     * @param airlines the airline-to-hall directory
     * @param badges the badge-to-user directory
     */
    public ParkingSimulation(ParkingLayout layout, ParkingService parking, SimulationClock clock,
                             Map<String, String> departures, Map<String, String> arrivals,
                             Map<String, String> airlines, Map<String, ParkingUser> badges) {
        this(layout, parking, clock, departures, arrivals, airlines, badges, null);
    }

    private ParkingSimulation(ParkingLayout layout, ParkingService parking, SimulationClock clock,
                              Map<String, String> departures, Map<String, String> arrivals,
                              Map<String, String> airlines, Map<String, ParkingUser> badges, FlightSchedule timetable) {
        this.clock = Objects.requireNonNull(clock);
        this.parking = parking;
        this.devices = new ParkingDeviceController(parking, layout);
        var departureData = Map.copyOf(departures);
        var arrivalData = Map.copyOf(arrivals);
        var airlineData = Map.copyOf(airlines);
        var badgeData = Map.copyOf(badges);
        for (String gate : layout.gates().keySet()) {
            var entrance = new SimulatedEntryGate(gate, devices, clock, departureData, arrivalData, airlineData, badgeData, timetable);
            var exit = new SimulatedExitGate(gate, devices, clock);
            entrances.put(gate, entrance);
            exits.put(gate, exit);
            devices.connectGate(gate, entrance.barrier(), exit.barrier());
        }
        for (var space : layout.spaces()) {
            var unit = new SimulatedSpaceUnit(space.id(), devices, clock);
            if (parking.permanentlyClosed(space.id())) unit.setEnabled(false);
            spaces.put(space.id(), unit);
            devices.connectSpace(space.id(), unit);
        }
    }

    public SimulatedEntryGate entrance(String gate) {
        return get(entrances, gate);
    }

    public SimulatedExitGate exit(String gate) {
        return get(exits, gate);
    }

    public SimulatedSpaceUnit space(long spaceId) {
        return get(spaces, spaceId);
    }

    public void setSpaceEnabled(long spaceId, boolean enabled) {
        devices.setSpaceEnabled(spaceId, enabled, clock.instant());
    }

    public void checkDeadlines() {
        checkDeadlines(clock.instant());
    }

    public void checkDeadlines(Instant at) {
        devices.checkDeadlines(Objects.requireNonNull(at));
    }

    public void resetForRun(Instant start) {
        clock.reset(start);
    }

    public void restore(List<SpaceState> states) {
        devices.restore(states);
    }

    public void clearRun() {
        devices.clearRun();
    }

    public void setSpacesEnabled(List<Long> spaces, boolean enabled, Instant at) {
        devices.setSpacesEnabled(spaces, enabled, at);
    }

    /**
     * Runs the action with the device controller and parking service locked in a consistent order.
     *
     * @param work the operation to execute
     */
    public void withParkingState(Runnable work) {
        synchronized (devices) {
            synchronized (parking) {
                work.run();
            }
        }
    }

    public void configureScenario(TrafficScenario scenario) {
        for (SimulatedEntryGate entrance : entrances.values()) {
            entrance.configureDirectories(scenario.departures(), scenario.arrivals(), scenario.airlines(),
                    scenario.badges());
        }
    }

    public void setSpaceEnabled(long spaceId, boolean enabled, Instant at) {
        devices.setSpaceEnabled(spaceId, enabled, at);
    }

    public void reportSpaceSelfTest(long spaceId, java.util.Set<tiei.ajp.project.device.SpaceDevice.Component> failed,
                                    Instant at) {
        devices.reportSpaceSelfTest(spaceId, failed, at);
    }

    public List<DeviceAlert> alerts() {
        return devices.alerts();
    }

    private static <K, V> V get(Map<K, V> connected, K id) {
        V device = connected.get(id);
        if (device == null) {
            throw new IllegalArgumentException("Unknown simulated device: " + id);
        }
        return device;
    }
}
