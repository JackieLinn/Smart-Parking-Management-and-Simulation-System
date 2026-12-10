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
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.service.ParkingService;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.Objects;

/**
 * Runs generated vehicle movements on one event thread through the simulated devices.
 */
public class TrafficSimulation {
    private final ParkingService parking;
    private final TrafficSettings settings;
    private final Instant start;
    private final SimulationClock clock;
    private final ParkingSimulation devices;
    private final List<String> gates;
    private final List<TrafficVehicleProfile> vehicleProfiles;
    private final Random random;
    private final Set<String> usedPlates = new HashSet<>();
    private final Set<YearMonth> scheduledBillingMonths = new HashSet<>();
    private final Map<String, Integer> peakOccupiedByZone = new HashMap<>();
    private final Map<String, VehicleVisit> waitingAtEntrance = new HashMap<>();
    private final PriorityQueue<ScheduledEvent> events = new PriorityQueue<>(
            Comparator.comparing((ScheduledEvent event) -> event.at).thenComparingLong(event -> event.order));
    private static final ZoneId BILLING_ZONE = ZoneId.of("Asia/Shanghai");
    private volatile Playback playback;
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
        this.start = start;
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
        layout.zones().forEach(zone -> peakOccupiedByZone.put(zone.code(), 0));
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
        if (events.isEmpty()) return waitingAtEntrance.isEmpty();
        Playback run = new Playback(clock.instant(), clock.timeScale(), events.element().at);
        playback = run;
        try {
            while (!events.isEmpty()) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException("Traffic simulation interrupted");
                }
                run.nextEventAt = events.element().at;
                Duration target = Duration.between(run.start, run.nextEventAt).dividedBy(run.rate);
                Duration remaining = target.minusNanos(System.nanoTime() - run.startedNanos);
                if (remaining.isPositive()) {
                    Thread.sleep(remaining);
                }
                runNextTime();
            }
            return waitingAtEntrance.isEmpty();
        } finally {
            playback = null;
        }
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
     * Advances the display between events without changing their timestamps or showing unprocessed time.
     */
    public Instant playbackTime() {
        Playback run = playback;
        if (run == null) return currentTime();
        Instant limit = run.nextEventAt;
        Duration elapsed = Duration.ofNanos(System.nanoTime() - run.startedNanos).multipliedBy(run.rate);
        Instant displayed = run.start.plus(elapsed);
        return displayed.isBefore(limit) ? displayed : limit;
    }

    public Instant nextEventTime() {
        Playback run = playback;
        return run == null ? null : run.nextEventAt;
    }

    /**
     * Returns the configured number of simulated seconds per real second.
     *
     * @return the playback rate
     */
    public int timeScale() {
        return clock.timeScale();
    }

    public Map<String, Integer> peakOccupiedByZone() {
        return Map.copyOf(peakOccupiedByZone);
    }

    private void runNextTime() {
        Instant at = events.element().at;
        clock.advanceBy(Duration.between(clock.instant(), at));
        do {
            events.remove().action.run();
            admitClearedVehicles();
        } while (!events.isEmpty() && events.element().at.equals(at));
        devices.checkDeadlines();
        parking.zoneOccupancy().forEach(zone -> peakOccupiedByZone.merge(
                zone.zoneCode(), zone.occupiedSpaces(), Math::max));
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
        Instant departureAt = profile.departingFlight() != null
                && settings.scenario.departures().containsKey(profile.departingFlight())
                ? start.plusSeconds(settings.scenario.departureOffsetsSeconds()
                .getOrDefault(profile.departingFlight(), 0L)) : null;
        EntryTerminalInput input = profile.terminalInput(stay, departureAt, profile.arrivingFlight() != null);
        devices.entrance(gate).scan(plate, profile.lengthMeters(), profile.widthMeters(), profile.heightMeters(), input);
        VehicleVisit visit = new VehicleVisit(plate, exit, stay, profile, random,
                settings.travelTime.toSeconds());
        waitingAtEntrance.put(plate, visit);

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
                schedule(clock.instant().plusSeconds(admitted.entryTravelSeconds), () -> park(admitted, spaceId));
                visit = waitingAtEntrance.get(entrance.barrier().authorizedPlate());
            }
        }
    }

    private void park(VehicleVisit visit, long spaceId) {
        Long wrongSpace = visit.wrongParking || visit.accessibleViolation
                ? wrongSpaceFor(visit, spaceId, visit.accessibleViolation) : null;
        if (wrongSpace == null && isOccupiedByAnotherVehicle(visit.plate, spaceId)) {
            schedule(clock.instant().plusSeconds(30), () -> park(visit, spaceId));
            return;
        }
        long observedSpaceId = wrongSpace == null ? spaceId : wrongSpace;
        boolean wrongParkingOccurred = wrongSpace != null;
        boolean accessibleViolationOccurred = wrongSpace != null && visit.accessibleViolation;
        devices.space(observedSpaceId).vehicleArrives(visit.plate);
        ParkingSession session = parking.findActiveSessionByPlate(visit.plate);
        if (wrongParkingOccurred) {
            parking.securityIncidents().stream().filter(item -> item.sessionId() == session.id())
                    .findFirst().ifPresent(incident -> schedulePatrolResponse(incident.id(), clock.instant()));
        }
        if (accessibleViolationOccurred) {
            long officerId = parking.securityIncidents().stream()
                    .filter(incident -> incident.sessionId() == session.id())
                    .map(incident -> incident.assignment() == null ? null : incident.assignment().officerId())
                    .filter(Objects::nonNull).findFirst().orElse(1L);
            parking.confirmAccessibleSpaceViolation(session.id(), observedSpaceId, officerId, clock.instant());
        }
        if (visit.cameraFault || visit.sensorFault) {
            schedule(clock.instant().plusSeconds(visit.profile.deviceFaultAfterSeconds()), () -> {
                SimulatedSpaceUnit unit = devices.space(spaceId);
                if (visit.cameraFault) unit.fail(tiei.ajp.project.device.SpaceDevice.Component.CAMERA);
                if (visit.sensorFault) unit.fail(tiei.ajp.project.device.SpaceDevice.Component.SENSOR);
                schedule(clock.instant().plusSeconds(visit.profile.deviceFaultDurationSeconds()), () -> {
                    if (visit.cameraFault) unit.repair(tiei.ajp.project.device.SpaceDevice.Component.CAMERA);
                    if (visit.sensorFault) unit.repair(tiei.ajp.project.device.SpaceDevice.Component.SENSOR);
                });
            });
        }
        schedule(clock.instant().plus(visit.stay), () -> leaveSpace(visit, observedSpaceId));
    }

    private boolean isOccupiedByAnotherVehicle(String plate, long spaceId) {
        return parking.parkingSessions().stream()
                .filter(session -> !session.plate().equals(plate))
                .anyMatch(session -> session.occupiesSpace(spaceId));
    }

    private Long wrongSpaceFor(VehicleVisit visit, long assignedSpaceId, boolean accessibleViolation) {
        return parking.parkingLayout().spaces().stream()
                .filter(space -> space.id() != assignedSpaceId && space.vehicleType() == visit.profile.vehicleType())
                .filter(space -> accessibleViolation ? space.accessible() : space.accessible() == visit.profile.needsAccessibleSpace())
                .filter(space -> !visit.profile.needsCharging() || space.hasCharger())
                .filter(space -> !parking.spaceUnavailable(space.id()))
                .filter(space -> parking.parkingSessions().stream().noneMatch(session ->
                        session.status() == ParkingSession.Status.PARKED
                                && session.lastOccupancy().spaceId() == space.id()))
                .findFirst().map(ParkingSpace::id).orElse(null);
    }

    private void leaveSpace(VehicleVisit visit, long spaceId) {
        devices.checkDeadlines(clock.instant());
        devices.space(spaceId).vehicleDeparts(visit.plate);
        schedule(clock.instant().plusSeconds(settings.travelTime.toSeconds()
                + (visit.exitDelayed ? visit.profile.exitDelaySeconds() : 0)), () -> leaveAirport(visit));
    }

    private void schedulePatrolResponse(long incidentId, Instant at) {
        var incident = parking.securityIncidents().stream().filter(item -> item.id() == incidentId)
                .findFirst().orElseThrow();
        if (incident.status() == tiei.ajp.project.model.SecurityIncident.Status.QUEUED) {
            schedule(at.plusSeconds(30), () -> schedulePatrolResponse(incidentId, clock.instant()));
            return;
        }
        if (incident.assignment() == null || incident.assignment().completedAt() != null) return;
        long officerId = incident.assignment().officerId();
        parking.reportPatrolMessage(incidentId, new PatrolMessage(officerId, PatrolMessage.Type.ARRIVED,
                "Simulated patrol arrived", at));
        parking.reportPatrolMessage(incidentId, new PatrolMessage(officerId, PatrolMessage.Type.DRIVER_NOTIFIED,
                "Simulated driver notified", at));
        schedule(at.plus(Duration.ofMinutes(3)).plusSeconds(1), () -> devices.checkDeadlines(clock.instant()));
    }

    private void scheduleBillingBoundary(YearMonth month) {
        if (!scheduledBillingMonths.add(month)) return;
        Instant boundary = month.plusMonths(1).atDay(1).atStartOfDay(BILLING_ZONE).toInstant();
        schedule(boundary, () -> debitCompletedMonthlyBills(month, boundary));
    }

    private void debitCompletedMonthlyBills(YearMonth month, Instant at) {
        parking.parkingSessions().stream()
                .filter(session -> session.exitedAt() != null && session.userId() != null)
                .filter(session -> session.userType() == UserType.AIRPORT_EMPLOYEE
                        || session.userType() == UserType.AIRLINE_STAFF)
                .filter(session -> YearMonth.from(session.exitedAt().atZone(BILLING_ZONE)).equals(month))
                .map(ParkingSession::userId).distinct()
                .forEach(userId -> parking.debitMonthlyBill(userId, month, at));
    }

    private void leaveAirport(VehicleVisit visit) {
        SimulatedExitGate exit = devices.exit(visit.exitGate);
        exit.scan(visit.plate);
        if (exit.charge().electronicPaymentAtExit().signum() > 0) {
            exit.pay(SimulatedExitGate.PaymentMethod.BANK_CARD, exit.charge().electronicPaymentAtExit(), true);
        } else {
            exit.settleWithoutElectronicPayment();
        }
        exit.cross(visit.plate);
        ParkingSession completed = parking.parkingSessions().stream()
                .filter(session -> session.plate().equals(visit.plate)).findFirst().orElseThrow();
        if (settings.automaticMonthlyBilling
                && (completed.userType() == UserType.AIRPORT_EMPLOYEE
                || completed.userType() == UserType.AIRLINE_STAFF)) {
            scheduleBillingBoundary(YearMonth.from(completed.exitedAt().atZone(BILLING_ZONE)));
        }
    }

    private void schedule(Instant at, Runnable action) {
        events.add(new ScheduledEvent(at, nextEventOrder++, action));
    }

    private static class Playback {
        private final Instant start;
        private final long startedNanos = System.nanoTime();
        private final int rate;
        private volatile Instant nextEventAt;

        private Playback(Instant start, int rate, Instant nextEventAt) {
            this.start = start;
            this.rate = rate;
            this.nextEventAt = nextEventAt;
        }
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
        private final boolean wrongParking;
        private final boolean accessibleViolation;
        private final boolean entryDelayed;
        private final boolean exitDelayed;
        private final boolean cameraFault;
        private final boolean sensorFault;
        private final long entryTravelSeconds;

        private VehicleVisit(String plate, String exitGate, Duration stay, TrafficVehicleProfile profile,
                             Random random, long defaultTravelSeconds) {
            this.plate = plate;
            this.exitGate = exitGate;
            this.stay = stay;
            this.profile = profile;
            wrongParking = occurs(random, profile.wrongParkingPercent());
            accessibleViolation = occurs(random, profile.accessibleViolationPercent());
            entryDelayed = occurs(random, profile.entryDelayPercent());
            exitDelayed = occurs(random, profile.exitDelayPercent());
            cameraFault = occurs(random, profile.cameraFaultPercent());
            sensorFault = occurs(random, profile.sensorFaultPercent());
            entryTravelSeconds = defaultTravelSeconds + (entryDelayed ? profile.entryDelaySeconds() : 0);
        }

        private static boolean occurs(Random random, int chancePercent) {
            return chancePercent > 0 && random.nextInt(100) < chancePercent;
        }
    }
}
