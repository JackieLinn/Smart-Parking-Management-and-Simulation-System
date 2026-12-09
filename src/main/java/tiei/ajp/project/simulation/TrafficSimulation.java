/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.PatrolMessage;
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
    private final List<TrafficVehicleProfile> vehicleProfiles;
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
        settings.scenario.validateFor(layout);
        if (sharedDevices != null) {
            sharedDevices.resetForRun(start);
        }
        gates = layout.gates().keySet().stream().sorted().toList();
        if (gates.isEmpty() || layout.hallCodes().isEmpty()) {
            throw new IllegalArgumentException("Traffic simulation requires at least one gate and one hall");
        }
        devices = sharedDevices == null ? new ParkingSimulation(layout, parking, clock) : sharedDevices;
        devices.configureScenario(settings.scenario);
        List<Long> temporarilyUnavailable = applyTemporaryCapacityReduction(layout.spaces(), start);
        if (!temporarilyUnavailable.isEmpty()) {
            schedule(start.plusSeconds(settings.scenario.temporaryUnavailableSeconds()), () ->
                    temporarilyUnavailable.forEach(spaceId -> devices.setSpaceEnabled(spaceId, true, clock.instant())));
        }
        random = new Random(settings.randomSeed);
        vehicleProfiles = allocateProfiles(settings.scenario.profiles(), settings.vehicleCount, random);
        arrivalsRemaining = settings.vehicleCount;
        parking.parkingSessions().forEach(session -> usedPlates.add(session.plate()));
        parking.entryQueueRequests().forEach(entry -> usedPlates.add(entry.request().licensePlate()));
        schedule(start, this::generateArrival);
    }

    private List<Long> applyTemporaryCapacityReduction(List<ParkingSpace> spaces, Instant at) {
        int percent = settings.scenario.temporaryUnavailableSpacePercent();
        if (percent == 0) return List.of();
        List<tiei.ajp.project.model.ParkingSpace> enabled = spaces.stream()
                .filter(space -> !parking.spaceUnavailable(space.id())).toList();
        int count = (int) Math.ceil(enabled.size() * percent / 100.0);
        List<Long> affected = enabled.stream().limit(count).map(tiei.ajp.project.model.ParkingSpace::id).toList();
        affected.forEach(spaceId -> devices.setSpaceEnabled(spaceId, false, at));
        return affected;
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
        TrafficVehicleProfile profile = vehicleProfiles.get(settings.vehicleCount - arrivalsRemaining);
        String plate;
        do {
            plate = profile.platePrefix() + "-" + nextPlate++;
        } while (!usedPlates.add(plate));

        String gate = gates.get(random.nextInt(gates.size()));
        String exit = gates.get(random.nextInt(gates.size()));
        Duration stay = profile.randomStay(random);
        EntryTerminalInput input = profile.terminalInput(stay);
        devices.entrance(gate).scan(plate, profile.lengthMeters(), profile.widthMeters(), profile.heightMeters(), input);
        waitingAtEntrance.put(plate, new VehicleVisit(plate, exit, stay, profile));

        if (--arrivalsRemaining > 0) {
            long gap = random.nextLong(settings.minArrivalGapSeconds, (long) settings.maxArrivalGapSeconds + 1);
            schedule(clock.instant().plusSeconds(gap), this::generateArrival);
        }
    }

    private static List<TrafficVehicleProfile> allocateProfiles(List<TrafficVehicleProfile> profiles, int count,
                                                                Random random) {
        int remaining = count - profiles.size();
        int[] allocated = new int[profiles.size()];
        double[] remainders = new double[profiles.size()];
        int assigned = 0;
        for (int index = 0; index < profiles.size(); index++) {
            double exact = remaining * profiles.get(index).sharePercent() / 100.0;
            allocated[index] = 1 + (int) Math.floor(exact);
            remainders[index] = exact - Math.floor(exact);
            assigned += allocated[index];
        }
        while (assigned < count) {
            int next = 0;
            for (int index = 1; index < remainders.length; index++) {
                if (remainders[index] > remainders[next]) next = index;
            }
            allocated[next]++;
            remainders[next] = -1;
            assigned++;
        }
        List<TrafficVehicleProfile> result = new java.util.ArrayList<>(count);
        for (int index = 0; index < profiles.size(); index++) {
            for (int copy = 0; copy < allocated[index]; copy++) result.add(profiles.get(index));
        }
        java.util.Collections.shuffle(result, random);
        return List.copyOf(result);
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
        long observedSpaceId = visit.profile.wrongParking() ? wrongSpaceFor(visit, spaceId) : spaceId;
        devices.space(observedSpaceId).vehicleArrives(visit.plate);
        if (visit.profile.wrongParking()) {
            var incident = parking.securityIncidents().stream()
                    .filter(item -> item.sessionId() == parking.findActiveSessionByPlate(visit.plate).id())
                    .findFirst().orElseThrow();
            if (incident.assignment() == null) {
                throw new IllegalStateException("Configured wrong parking requires an available patrol officer");
            }
            long officerId = incident.assignment().officerId();
            Instant at = clock.instant();
            parking.reportPatrolMessage(incident.id(), new PatrolMessage(officerId, PatrolMessage.Type.ARRIVED,
                    "Simulated patrol arrived", at));
            parking.reportPatrolMessage(incident.id(), new PatrolMessage(officerId, PatrolMessage.Type.DRIVER_NOTIFIED,
                    "Simulated driver notified", at));
        }
        schedule(clock.instant().plus(visit.stay), () -> leaveSpace(visit, observedSpaceId));
    }

    private long wrongSpaceFor(VehicleVisit visit, long assignedSpaceId) {
        return parking.parkingLayout().spaces().stream()
                .filter(space -> space.id() != assignedSpaceId && space.vehicleType() == visit.profile.vehicleType())
                .filter(space -> space.accessible() == visit.profile.needsAccessibleSpace())
                .filter(space -> !visit.profile.needsCharging() || space.hasCharger())
                .filter(space -> !parking.spaceUnavailable(space.id()))
                .filter(space -> parking.parkingSessions().stream().noneMatch(session ->
                        session.holdsSpace() && session.spaceId() == space.id()
                                || session.status() == ParkingSession.Status.PARKED
                                && session.lastOccupancy().spaceId() == space.id()))
                .findFirst().map(ParkingSpace::id)
                .orElseThrow(() -> new IllegalStateException("No free space is available for the configured wrong-parking event"));
    }

    private void leaveSpace(VehicleVisit visit, long spaceId) {
        devices.checkDeadlines(clock.instant());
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
        private final TrafficVehicleProfile profile;

        private VehicleVisit(String plate, String exitGate, Duration stay, TrafficVehicleProfile profile) {
            this.plate = plate;
            this.exitGate = exitGate;
            this.stay = stay;
            this.profile = profile;
        }
    }
}
