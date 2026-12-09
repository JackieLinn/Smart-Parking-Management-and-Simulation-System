/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.service.ParkingService;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;

/**
 * Runs generated vehicle movements on one event thread through the simulated devices.
 */
public class TrafficSimulation {
    private final ParkingService parking;
    private final TrafficSettings settings;
    private final SimulationClock clock;
    private final ParkingSimulation devices;
    private final List<String> gates;
    private final List<String> halls;
    private final Random random;
    private final Set<String> usedPlates = new HashSet<>();
    private final Map<String, VehicleVisit> waitingAtEntrance = new HashMap<>();
    private final PriorityQueue<ScheduledEvent> events = new PriorityQueue<>(
            Comparator.comparing((ScheduledEvent event) -> event.at).thenComparingLong(event -> event.order));
    private int arrivalsRemaining;
    private long nextPlate = 1;
    private long nextEventOrder;

    public TrafficSimulation(ParkingLayout layout, ParkingService parking, Instant start, TrafficSettings settings) {
        this(layout, parking, start, settings, new SimulationClock(start, settings.timeScale), null);
    }

    public TrafficSimulation(ParkingLayout layout, ParkingService parking, Instant start, TrafficSettings settings,
                             SimulationClock clock, ParkingSimulation sharedDevices) {
        this.parking = parking;
        this.settings = settings;
        this.clock = clock;
        if (clock.timeScale() != settings.timeScale) {
            throw new IllegalArgumentException("Clock rate does not match the traffic settings");
        }
        if (sharedDevices != null) {
            sharedDevices.resetForRun(start);
        }
        gates = layout.gates().keySet().stream().sorted().toList();
        halls = layout.hallCodes();
        if (gates.isEmpty() || halls.isEmpty()) {
            throw new IllegalArgumentException("Traffic simulation requires at least one gate and one hall");
        }
        devices = sharedDevices == null ? new ParkingSimulation(layout, parking, clock) : sharedDevices;
        random = new Random(settings.randomSeed);
        arrivalsRemaining = settings.vehicleCount;
        parking.parkingSessions().forEach(session -> usedPlates.add(session.plate()));
        parking.entryQueueRequests().forEach(entry -> usedPlates.add(entry.request().licensePlate()));
        schedule(start, this::generateArrival);
    }

    /**
     * Runs events immediately in simulation time. A blocked entrance can be retried after availability changes.
     *
     * @return whether all generated vehicles completed their visits
     */
    public boolean runToEnd() {
        admitClearedVehicles();
        while (!events.isEmpty()) {
            runNextTime();
        }
        return waitingAtEntrance.isEmpty();
    }

    /**
     * Runs the same events with real-time delays scaled by the configuration.
     *
     * @return whether all generated vehicles completed their visits
     * @throws InterruptedException if interrupted while waiting for the next event
     */
    public boolean runAtConfiguredSpeed() throws InterruptedException {
        admitClearedVehicles();
        Instant simulationStart = clock.instant();
        long realStart = System.nanoTime();
        while (!events.isEmpty()) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Traffic simulation interrupted");
            }
            Duration target = Duration.between(simulationStart, events.element().at).dividedBy(clock.timeScale());
            Duration remaining = target.minusNanos(System.nanoTime() - realStart);
            if (remaining.isPositive()) {
                Thread.sleep(remaining);
            }
            runNextTime();
        }
        return waitingAtEntrance.isEmpty();
    }

    public ParkingSimulation devices() {
        return devices;
    }

    /**
     * Returns the simulation time of the most recent event, or the initial time before the first event.
     *
     * @return the simulation event time
     */
    public Instant currentTime() {
        return clock.instant();
    }

    /**
     * Returns the configured number of simulated seconds per real second.
     *
     * @return the playback rate
     */
    public int timeScale() {
        return clock.timeScale();
    }

    private void runNextTime() {
        Instant at = events.element().at;
        clock.advanceBy(Duration.between(clock.instant(), at));
        do {
            events.remove().action.run();
            admitClearedVehicles();
        } while (!events.isEmpty() && events.element().at.equals(at));
        devices.checkDeadlines();
    }

    private void generateArrival() {
        String plate;
        do {
            plate = "SIM-" + nextPlate++;
        } while (!usedPlates.add(plate));

        String gate = gates.get(random.nextInt(gates.size()));
        String exit = gates.get(random.nextInt(gates.size()));
        String hall = halls.get(random.nextInt(halls.size()));
        Duration stay = Duration.ofMinutes(random.nextLong(settings.minStayMinutes,
                (long) settings.maxStayMinutes + 1));
        EntryTerminalInput input = new EntryTerminalInput(hall, null, null, null, null, stay,
                false, false, false);
        devices.entrance(gate).scan(plate, 4.4, 1.8, 1.5, input);
        waitingAtEntrance.put(plate, new VehicleVisit(plate, exit, stay));

        if (--arrivalsRemaining > 0) {
            long gap = random.nextLong(settings.minArrivalGapSeconds, (long) settings.maxArrivalGapSeconds + 1);
            schedule(clock.instant().plusSeconds(gap), this::generateArrival);
        }
    }

    private void admitClearedVehicles() {
        if (waitingAtEntrance.isEmpty()) {
            return;
        }
        for (String gate : gates) {
            SimulatedEntryGate entrance = devices.entrance(gate);
            VehicleVisit visit = waitingAtEntrance.get(entrance.barrier().authorizedPlate());
            while (visit != null) {
                long spaceId = parking.findActiveSessionByPlate(visit.plate).spaceId();
                entrance.cross(visit.plate);
                waitingAtEntrance.remove(visit.plate);
                VehicleVisit admitted = visit;
                schedule(clock.instant().plus(settings.travelTime), () -> park(admitted, spaceId));
                visit = waitingAtEntrance.get(entrance.barrier().authorizedPlate());
            }
        }
    }

    private void park(VehicleVisit visit, long spaceId) {
        devices.space(spaceId).vehicleArrives(visit.plate);
        schedule(clock.instant().plus(visit.stay), () -> leaveSpace(visit, spaceId));
    }

    private void leaveSpace(VehicleVisit visit, long spaceId) {
        devices.space(spaceId).vehicleDeparts(visit.plate);
        schedule(clock.instant().plus(settings.travelTime), () -> leaveAirport(visit));
    }

    private void leaveAirport(VehicleVisit visit) {
        SimulatedExitGate exit = devices.exit(visit.exitGate);
        exit.scan(visit.plate);
        exit.pay(SimulatedExitGate.PaymentMethod.BANK_CARD, exit.charge().electronicPaymentAtExit(), true);
        exit.cross(visit.plate);
    }

    private void schedule(Instant at, Runnable action) {
        events.add(new ScheduledEvent(at, nextEventOrder++, action));
    }

    private static class ScheduledEvent {
        private final Instant at;
        private final long order;
        private final Runnable action;

        private ScheduledEvent(Instant at, long order, Runnable action) {
            this.at = at;
            this.order = order;
            this.action = action;
        }
    }

    private static class VehicleVisit {
        private final String plate;
        private final String exitGate;
        private final Duration stay;

        private VehicleVisit(String plate, String exitGate, Duration stay) {
            this.plate = plate;
            this.exitGate = exitGate;
            this.stay = stay;
        }
    }
}
