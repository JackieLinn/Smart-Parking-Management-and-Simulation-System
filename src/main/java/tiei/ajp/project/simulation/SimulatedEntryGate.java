/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import tiei.ajp.project.device.ParkingDeviceController;
import tiei.ajp.project.model.EntryQueueRequest;
import tiei.ajp.project.model.ParkingRequest;
import tiei.ajp.project.model.ParkingUser;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.repository.FlightSchedule;

import java.util.Locale;
import java.util.Map;

/**
 * Simulates an entrance camera, input terminal and barrier.
 */
public class SimulatedEntryGate implements TrafficDevices.Entrance {
    private final String code;
    private final ParkingDeviceController controller;
    private final SimulationClock clock;
    private final FlightSchedule timetable;
    private final SimulatedBarrier barrier = new SimulatedBarrier();
    private final SimulatedCamera camera = new SimulatedCamera();
    private Map<String, String> departures;
    private Map<String, String> arrivals;
    private Map<String, String> airlines;
    private Map<String, ParkingUser> badges;

    SimulatedEntryGate(String code, ParkingDeviceController controller, SimulationClock clock,
                       Map<String, String> departures, Map<String, String> arrivals, Map<String, String> airlines,
                       Map<String, ParkingUser> badges, FlightSchedule timetable) {
        this.timetable = timetable;
        this.code = code;
        this.controller = controller;
        this.clock = clock;
        this.departures = departures;
        this.arrivals = arrivals;
        this.airlines = airlines;
        this.badges = badges;
    }

    void configureDirectories(Map<String, String> departures, Map<String, String> arrivals,
                              Map<String, String> airlines, Map<String, ParkingUser> badges) {
        this.departures = Map.copyOf(departures);
        this.arrivals = Map.copyOf(arrivals);
        this.airlines = Map.copyOf(airlines);
        this.badges = Map.copyOf(badges);
    }

    /**
     * Captures the vehicle's plate and dimensions and submits the terminal's answers.
     *
     * @param plate the vehicle registration plate
     * @param length the measured vehicle length in meters
     * @param width the measured vehicle width in meters
     * @param height the measured vehicle height in meters
     * @param input the information captured by the entry terminal
     * @return the entry request accepted into the parking workflow
     */
    public EntryQueueRequest scan(String plate, double length, double width, double height, EntryTerminalInput input) {
        String reading = camera.capturePlate(plate);
        VehicleType vehicle = classify(length, width, height);
        var at = clock.instant();
        var flight = timetable == null ? null
                : input.departingFlight() != null ? timetable.flight(input.departingFlight(), "DEPARTURE", null, at)
                : input.arrivingFlight() != null ? timetable.flight(input.arrivingFlight(), "ARRIVAL", null, at)
                : input.hall() == null && input.airline() != null ? timetable.flight(null, null, input.airline(), at)
                : null;
        String hall = flight == null ? destination(input) : flight.hall();
        ParkingUser user = lookup(badges, input.badge(), "badge");
        var stay = input.intendedStay() == null ? new ParkingRequest(reading).intendedStay() : input.intendedStay();
        String departure = input.departingFlight();
        String arrival = input.arrivingFlight();
        var departingAt = input.departingFlightAt();
        if (flight != null && departure != null) {
            departure = flight.number();
            departingAt = flight.at();
        } else if (flight != null && arrival != null) {
            arrival = flight.number();
        }
        ParkingRequest request = new ParkingRequest(reading, vehicle, stay, input.needsCharging(),
                input.needsAccessibleSpace(), input.verifiedAccessiblePermit(), hall, departure,
                arrival, flight == null ? input.airline() : flight.airline(), departingAt, input.arrivalFlight());
        return controller.scanEntrance(code, request, user, at, length, width, height);
    }

    public boolean isOpen() {
        return barrier.isOpen();
    }

    @Override
    public String authorizedPlate() {
        return barrier.authorizedPlate();
    }

    /**
     * Reports a crossing after the barrier has opened for the plate.
     *
     * @param plate the vehicle registration plate
     */
    public void cross(String plate) {
        String reading = camera.capturePlate(plate);
        barrier.requirePassage(reading);
        controller.crossEntrance(code, reading, clock.instant());
    }

    SimulatedBarrier barrier() {
        return barrier;
    }

    private String destination(EntryTerminalInput input) {
        String hall = normalize(input.hall());
        if (hall != null) {
            return hall;
        }
        String departing = lookup(departures, input.departingFlight(), "departing flight");
        if (departing != null) {
            return departing;
        }
        String arriving = lookup(arrivals, input.arrivingFlight(), "arriving flight");
        if (arriving != null) {
            return arriving;
        }
        String airlineHall = lookup(airlines, input.airline(), "airline");
        if (airlineHall != null) {
            return airlineHall;
        }
        throw new IllegalArgumentException("Enter a hall, flight number or airline");
    }

    private static <T> T lookup(Map<String, T> directory, String input, String label) {
        String code = normalize(input);
        if (code == null) {
            return null;
        }
        T value = directory.get(code);
        if (value == null) {
            throw new IllegalArgumentException("Unknown " + label + ": " + code);
        }
        return value;
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.strip().toUpperCase(Locale.ROOT);
    }

    private static VehicleType classify(double length, double width, double height) {
        if (!(Double.isFinite(length) && Double.isFinite(width) && Double.isFinite(height)
                && length > 0 && width > 0 && height > 0)) {
            throw new IllegalArgumentException("Vehicle dimensions must be positive meters");
        }
        if (length > 5.5 || width > 2.2 || height > 2.2) {
            return VehicleType.LARGE_VEHICLE;
        }
        return width <= 1.1 && length <= 3 ? VehicleType.MOTORCYCLE : VehicleType.CAR;
    }
}
