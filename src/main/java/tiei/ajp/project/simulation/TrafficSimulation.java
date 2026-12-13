/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.PatrolMessage;
import tiei.ajp.project.model.UserType;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.repository.SimulationStore;
import tiei.ajp.project.repository.SimulationStore.Run;
import tiei.ajp.project.device.SpaceDevice;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

/**
 * Runs generated vehicle movements on one event thread through the simulated devices.
 */
public class TrafficSimulation {
    private final ParkingService parking;
    private final TrafficSettings settings;
    private final Instant start;
    private final SimulationClock clock;
    private final TrafficDevices devices;
    private final List<String> gates;
    private final List<TrafficVehicleProfile> vehicleProfiles;
    private final Random random;
    private final SimulationStore store;
    private final Map<String, TrafficVehicleProfile> profiles = new HashMap<>();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final java.time.format.DateTimeFormatter MYSQL_TIME =
            java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSSSSS");
    private long completedEvents;
    private final com.fasterxml.jackson.databind.node.ArrayNode eventCompletions = JSON.createArrayNode();
    private final Set<String> usedPlates = new HashSet<>();
    private final Set<YearMonth> scheduledBillingMonths = new HashSet<>();
    private final Map<String, Integer> peakOccupiedByZone = new HashMap<>();
    private final Map<String, Integer> allocationPauseEpisodesByZone = new HashMap<>();
    private final Map<String, Boolean> allocationWasPausedByZone = new HashMap<>();
    private final Map<String, VehicleVisit> waitingAtEntrance = new HashMap<>();
    private final Map<String, RepeatVehicle> repeatVehicles = new HashMap<>();
    private final List<ZoneDestination> zoneDestinations;
    private final PriorityQueue<ScheduledEvent> events = new PriorityQueue<>(
            Comparator.comparing((ScheduledEvent event) -> event.at).thenComparingLong(event -> event.order));
    private final ZoneId billingZone;
    private volatile Playback playback;
    private volatile boolean stopRequested;
    private volatile boolean saving;
    private SimulationWriter writer;
    private final ConcurrentLinkedQueue<PatrolAction> patrolActions = new ConcurrentLinkedQueue<>();
    private boolean acceptingPatrolActions = true;
    private int arrivalsRemaining;
    private int onSite;
    private long nextPlate = 1;
    private long nextEventOrder;

    public TrafficSimulation(ParkingLayout layout, ParkingService parking, Instant start, TrafficSettings settings) {
        this(layout, parking, start, settings, new SimulationClock(start, settings.timeScale), null);
    }

    public TrafficSimulation(ParkingLayout layout, ParkingService parking, Instant start, TrafficSettings settings,
                             SimulationClock clock, ParkingSimulation sharedDevices) {
        this(layout, parking, start, settings, clock, sharedDevices, null, null, null);
    }

    public TrafficSimulation(ParkingLayout layout, ParkingService parking, Instant start, TrafficSettings settings,
                             SimulationClock clock, TrafficDevices sharedDevices, SimulationStore store,
                             Run resumed, Run replaced) {
        this.parking = parking;
        this.store = store;
        billingZone = parking.billingZone();
        this.settings = settings;
        this.start = resumed == null ? start : Instant.parse(json(resumed.config()).path("start").asText());
        this.clock = clock;
        if (clock.timeScale() != settings.timeScale) {
            throw new IllegalArgumentException("Clock rate does not match the traffic settings");
        }
        settings.validateFor(layout, parking.transportStayLimit());
        var percentages = settings.zonePercentages();
        zoneDestinations = layout.zones().stream().filter(zone -> percentages.getOrDefault(zone.code(), 0) > 0)
                .map(zone -> new ZoneDestination(zone.hallCodes(), percentages.get(zone.code()))).toList();
        if (sharedDevices != null) {
            sharedDevices.resetForRun(resumed == null ? start : resumed.at());
        } else if (resumed != null) {
            clock.reset(resumed.at());
        }
        gates = layout.gates().keySet().stream().sorted().toList();
        if (gates.isEmpty() || layout.hallCodes().isEmpty()) {
            throw new IllegalArgumentException("Traffic simulation requires at least one gate and one hall");
        }
        devices = sharedDevices == null ? new ParkingSimulation(layout, parking, clock) : sharedDevices;
        devices.configureScenario(settings.scenario);
        settings.scenario.profiles().forEach(profile -> profiles.put(profile.code(), profile));
        random = new Random(settings.randomSeed);
        int vehicleCount = settings.vehicleCountFor(layout.spaces().size());
        vehicleProfiles = allocateProfiles(settings.scenario.profiles(), vehicleCount, random);
        arrivalsRemaining = vehicleCount;
        if (store == null || resumed != null) {
            parking.parkingSessions().forEach(session -> usedPlates.add(session.plate()));
            parking.entryQueueRequests().forEach(entry -> usedPlates.add(entry.request().licensePlate()));
            if (settings.maxOnSite() > 0) {
                onSite = (int) parking.activeParkingSessions().stream().filter(visit -> visit.enteredAt() != null).count();
            }
        }
        layout.zones().forEach(zone -> {
            peakOccupiedByZone.put(zone.code(), 0);
            allocationPauseEpisodesByZone.put(zone.code(), 0);
            allocationWasPausedByZone.put(zone.code(), false);
        });
        if (resumed != null) {
            parking.resumeAutomaticRun();
            restoreSchedule(resumed);
        } else if (store == null) startSchedule(layout);
        else {
            devices.clearRun();
            transaction(() -> {
                if (replaced != null) store.cancelUnfinishedRun(replaced.id());
                parking.beginAutomaticRun(start, settings.timeScale, vehicleCount, settings.randomSeed,
                        settings.snapshot(start, vehicleCount));
                startSchedule(layout);
                saveProgress();
            });
        }
    }

    private void startSchedule(ParkingLayout layout) {
        List<Long> unavailable = applyTemporaryCapacityReduction(layout.spaces(), start);
        if (!unavailable.isEmpty()) {
            schedule(start.plusSeconds(settings.scenario.temporaryUnavailableSeconds()), EventType.DEVICE_REPAIR,
                    event("spaces", unavailable));
        }
        if (settings.scenario.arrivalPlan() == null) schedule(start, EventType.GENERATE_ARRIVAL, event());
        else scheduleArrivalPlan(settings.scenario.arrivalPlan().scaledTo(vehicleProfiles.size()));
    }

    /**
     * Rebuilds the schedule from the latest committed progress, entrance queue payloads and pending event rows.
     * The historical checkpoints record earlier positions. Resumption uses the progress stored on the run.
     *
     * @param resumed the unfinished run and its saved progress
     */
    private void restoreSchedule(Run resumed) {
        var progress = resumed.progress() == null ? JSON.createObjectNode() : json(resumed.progress());
        nextPlate = progress.path("nextPlate").asLong(1);
        arrivalsRemaining = progress.path("remaining").asInt(vehicleProfiles.size());
        completedEvents = progress.path("completed").asLong();
        if (progress.has("repeatVehicles")) {
            repeatVehicles.putAll(JSON.convertValue(progress.get("repeatVehicles"),
                    new TypeReference<Map<String, RepeatVehicle>>() {
                    }));
        }
        lastCheckpoint = completedEvents / 100;
        store.waitingPlans().stream().map(TrafficSimulation::json).map(this::restoreVehicle)
                .forEach(visit -> waitingAtEntrance.put(visit.plate, visit));
        for (var stored : store.pendingEvents()) {
            var type = EventType.valueOf(stored.type());
            var payload = json(stored.payload());
            events.add(new ScheduledEvent(stored.at(), stored.sequence(), type, payload));
            if (type == EventType.MONTHLY_BILLING)
                scheduledBillingMonths.add(YearMonth.parse(payload.path("month").asText()));
        }
        nextEventOrder = store.nextEvent();
    }

    private List<Long> applyTemporaryCapacityReduction(List<ParkingSpace> spaces, Instant at) {
        int percent = settings.scenario.temporaryUnavailableSpacePercent();
        if (percent == 0) return List.of();
        List<tiei.ajp.project.model.ParkingSpace> enabled = spaces.stream()
                .filter(space -> !parking.spaceUnavailable(space.id())).toList();
        int count = (int) Math.ceil(enabled.size() * percent / 100.0);
        List<Long> affected = enabled.stream().limit(count).map(tiei.ajp.project.model.ParkingSpace::id).toList();
        devices.setSpacesEnabled(affected, false, at);
        return affected;
    }

    /**
     * Runs events immediately in simulation time. A blocked entrance can be retried after availability changes.
     *
     * @return whether all generated vehicles completed their visits
     */
    public boolean runToEnd() {
        try {
            return runTraffic(false);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Traffic simulation interrupted", error);
        }
    }

    /**
     * Runs traffic at the configured speed and skips idle waits for monthly billing after traffic clears.
     *
     * @return whether all generated vehicles completed their visits
     * @throws InterruptedException if interrupted while waiting for the next event
     */
    public boolean runAtConfiguredSpeed() throws InterruptedException {
        return runTraffic(true);
    }

    private boolean runTraffic(boolean paced) throws InterruptedException {
        if (store == null) admitClearedVehicles();
        if (events.isEmpty()) {
            closePatrolActions();
            return finishRun();
        }
        Playback run = paced ? new Playback(clock.instant(), clock.timeScale(), events.element().at) : null;
        playback = run;
        writer = store == null || store.inTransaction() ? null : new SimulationWriter(store);
        try {
            try {
                while (!events.isEmpty()) {
                    checkRunning();
                    processPatrolActions();
                    var next = events.element();
                    if (run != null && next.type == EventType.MONTHLY_BILLING
                            && arrivalsRemaining == 0 && waitingAtEntrance.isEmpty()
                            && parking.activeParkingSessions().isEmpty()) {
                        // Rebase playback at the billing date while keeping the event's original timestamp.
                        run = new Playback(next.at, run.rate, next.at);
                        playback = run;
                        runNextTime(next.at);
                    } else {
                        runNextTime(run == null ? Instant.MAX : waitForEvent(run));
                    }
                }
            } finally {
                closePatrolActions();
                playback = null;
                if (writer != null) {
                    saving = true;
                    writer.close();
                    writer.checkFailure();
                }
            }
            return finishRun();
        } finally {
            saving = false;
            writer = null;
        }
    }

    private void checkRunning() throws InterruptedException {
        if (writer != null) writer.checkFailure();
        if (stopRequested || Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("Traffic simulation interrupted");
        }
    }

    /**
     * Waits until the next event is due at the configured playback rate and drains patrol actions during the wait.
     *
     * @param run the active playback timing state
     * @return the latest simulated time due at the current wall-clock instant
     * @throws InterruptedException if playback is stopped or interrupted while waiting
     */
    private Instant waitForEvent(Playback run) throws InterruptedException {
        run.nextEventAt = events.element().at;
        Duration target = Duration.between(run.start, run.nextEventAt).dividedBy(run.rate);
        Duration remaining = target.minusNanos(System.nanoTime() - run.startedNanos);
        while (remaining.isPositive()) {
            checkRunning();
            processPatrolActions();
            Duration step = remaining.compareTo(Duration.ofMillis(100)) > 0
                    ? Duration.ofMillis(100) : remaining;
            Thread.sleep(step);
            remaining = target.minusNanos(System.nanoTime() - run.startedNanos);
        }
        return run.start.plus(Duration.ofNanos(System.nanoTime() - run.startedNanos).multipliedBy(run.rate));
    }

    /**
     * Queues a patrol action for the event thread and completes its future after the action is applied and any recorded writes commit.
     *
     * @param command the patrol action to execute at a simulation timestamp
     * @return a future that completes after the action and any associated database writes
     */
    public synchronized CompletableFuture<Void> submitPatrolAction(Consumer<Instant> command) {
        if (!acceptingPatrolActions) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("The simulation has stopped; refresh the selection"));
        }
        var result = new CompletableFuture<Void>();
        patrolActions.add(new PatrolAction(command, result));
        return result;
    }

    private synchronized void closePatrolActions() {
        PatrolAction action;
        acceptingPatrolActions = false;
        while ((action = patrolActions.poll()) != null) {
            action.result().completeExceptionally(new IllegalArgumentException("The simulation has stopped; refresh the selection"));
        }
    }

    private void processPatrolActions() throws InterruptedException {
        PatrolAction action;
        while ((action = patrolActions.poll()) != null) {
            var current = action;
            Runnable command = () -> current.command().accept(clock.instant());
            try {
                if (writer != null) {
                    var batch = store.recordWrites(() -> devices.withParkingState(command));
                    writer.submit(batch, current.result());
                } else {
                    if (store == null) devices.withParkingState(command);
                    else transaction(command);
                    current.result().complete(null);
                }
            } catch (IllegalArgumentException error) {
                current.result().completeExceptionally(error);
            } catch (RuntimeException | InterruptedException error) {
                current.result().completeExceptionally(error);
                throw error;
            }
        }
    }

    private record PatrolAction(Consumer<Instant> command, CompletableFuture<Void> result) {
    }

    public boolean isSaving() {
        return saving;
    }

    public TrafficDevices devices() {
        return devices;
    }

    /**
     * Requests an interruption at the next playback or event-processing check.
     */
    public void requestStop() {
        stopRequested = true;
    }

    private boolean finishRun() {
        boolean complete = waitingAtEntrance.isEmpty();
        if (store != null) {
            store.updateRun(complete ? "COMPLETED" : "PAUSED", clock.instant(),
                    vehicleProfiles.size() - arrivalsRemaining);
            parking.finishAutomaticRun(complete);
        }
        return complete;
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
     *
     * @return the current display time capped at the next event during playback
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

    public boolean limitsOnSiteTraffic() {
        return settings.maxOnSite() > 0;
    }

    public Map<String, Integer> peakOccupiedByZone() {
        return Map.copyOf(peakOccupiedByZone);
    }

    public Map<String, Integer> allocationPauseEpisodesByZone() {
        return Map.copyOf(allocationPauseEpisodesByZone);
    }

    /**
     * Processes events through the configured write path and releases the parking locks before submitting a recorded batch.
     *
     * @param ready the latest simulation time eligible for this batch
     * @throws InterruptedException if the thread is interrupted while queueing the recorded batch
     */
    private void runNextTime(Instant ready) throws InterruptedException {
        if (store == null) {
            processTime();
        } else if (writer == null) {
            transaction(() -> processBatch(ready));
        } else {
            // Submit after releasing the locks used to read the live interface.
            var batch = store.recordWrites(() -> devices.withParkingState(() -> processBatch(ready)));
            writer.submit(batch);
        }
    }

    private void transaction(Runnable work) {
        devices.withParkingState(() -> store.transaction(() -> {
            work.run();
            return null;
        }));
    }

    /**
     * Processes due events, marks their event rows complete and saves progress in the same batch.
     *
     * @param ready the latest simulation time eligible for this batch
     */
    private void processBatch(Instant ready) {
        long firstEvent = completedEvents;
        processTime();
        while (completedEvents - firstEvent < 48 && !events.isEmpty() && !events.element().at.isAfter(ready)
                && !stopRequested && !Thread.currentThread().isInterrupted()) {
            processTime();
        }
        store.completeEvents(eventCompletions.toString());
        eventCompletions.removeAll();
        saveProgress();
    }

    private void processTime() {
        Instant at = events.element().at;
        clock.advanceBy(Duration.between(clock.instant(), at));
        do {
            var event = events.remove();
            execute(event);
            admitClearedVehicles();
            recordZoneOccupancy();
            if (store != null) eventCompletions.add(event.order);
            completedEvents++;
        } while (!events.isEmpty() && events.element().at.equals(at));
        devices.checkDeadlines();
    }

    /**
     * Stores the latest resume position after each batch and adds a historical checkpoint when the completed-event count crosses a 100-event boundary.
     */
    private void saveProgress() {
        String state = event("nextPlate", nextPlate, "remaining", arrivalsRemaining, "completed", completedEvents,
                "repeatVehicles", repeatVehicles).toString();
        store.saveProgress(state, clock.instant(), vehicleProfiles.size() - arrivalsRemaining);
        if (completedEvents / 100 > lastCheckpoint) {
            lastCheckpoint = completedEvents / 100;
            store.checkpoint(completedEvents, clock.instant(), state);
        }
    }

    private long lastCheckpoint;

    private void recordZoneOccupancy() {
        parking.zoneOccupancy().forEach(zone -> {
            peakOccupiedByZone.merge(zone.zoneCode(), zone.occupiedSpaces(), Math::max);
            boolean paused = zone.allocationPaused();
            if (paused && !allocationWasPausedByZone.get(zone.zoneCode())) {
                allocationPauseEpisodesByZone.merge(zone.zoneCode(), 1, Integer::sum);
            }
            allocationWasPausedByZone.put(zone.zoneCode(), paused);
        });
    }

    private void generateArrival() {
        TrafficVehicleProfile profile = vehicleProfiles.get(vehicleProfiles.size() - arrivalsRemaining);
        generateArrival(profile, null, true);
    }

    private void generateArrival(TrafficVehicleProfile profile, String hallOverride, boolean continueGapSchedule) {
        String plate;
        do {
            plate = profile.platePrefix() + "-" + nextPlate++;
        } while (!usedPlates.add(plate));

        var repeat = repeatVehicles.get(profile.code());
        if (repeat != null && !repeat.returned()) {
            // Consume the ordinary plate number so the random draw and later arrivals stay the same.
            plate = repeat.plate();
            repeatVehicles.put(profile.code(), new RepeatVehicle(plate, true));
        }
        Random visitRandom = store == null ? random : new Random(settings.randomSeed ^ nextPlate);
        String gate = gates.get(visitRandom.nextInt(gates.size()));
        String exit = gates.get(visitRandom.nextInt(gates.size()));
        Duration stay = profile.randomStay(visitRandom);
        TrafficScenario.ArrivalPlan plan = settings.scenario.arrivalPlan();
        if (plan != null && plan.drainHours() > 0) {
            Instant arrivalCutoff = start.plusSeconds(plan.windowSeconds());
            Duration finalStay = Duration.ofHours(plan.drainHours()).dividedBy(2);
            // Leave half of the drain window for entrance queues and driving.
            Instant targetDeparture = arrivalCutoff.plus(finalStay);
            if (clock.instant().plus(stay).isAfter(targetDeparture) && stay.compareTo(finalStay) > 0) {
                stay = finalStay;
            }
        }
        Instant departureAt = scheduledDepartureAt(profile);
        if (!zoneDestinations.isEmpty() && profile.acceptsHallOverride()) hallOverride = configuredHall();
        EntryTerminalInput input = profile.terminalInput(stay, departureAt, profile.arrivingFlight() != null,
                hallOverride);
        var entry = devices.entrance(gate).scan(plate, profile.lengthMeters(), profile.widthMeters(), profile.heightMeters(), input);
        VehicleVisit visit = new VehicleVisit(plate, exit, stay, profile, visitRandom,
                settings.travelTime.toSeconds());
        if (store != null) store.waitingPlan(entry.id(), vehicle(visit).toString());
        waitingAtEntrance.put(plate, visit);

        if (--arrivalsRemaining > 0 && continueGapSchedule) {
            long gap = visitRandom.nextLong(settings.minArrivalGapSeconds, (long) settings.maxArrivalGapSeconds + 1);
            schedule(clock.instant().plusSeconds(gap), EventType.GENERATE_ARRIVAL, event());
        }
    }

    private record ZoneDestination(List<String> halls, int percentage) {
    }

    private record RepeatVehicle(String plate, boolean returned) {
    }

    private String configuredHall() {
        var draw = new Random(settings.randomSeed ^ Long.rotateLeft(nextPlate, 23));
        int choice = draw.nextInt(100);
        for (var destination : zoneDestinations) {
            choice -= destination.percentage();
            if (choice < 0) return destination.halls().get(draw.nextInt(destination.halls().size()));
        }
        throw new IllegalStateException("Zone percentages do not total 100");
    }

    private Instant scheduledDepartureAt(TrafficVehicleProfile profile) {
        if (profile.departingFlight() == null) {
            return null;
        }
        Instant firstDeparture = start.plusSeconds(settings.scenario.departureOffsetsSeconds()
                .getOrDefault(profile.departingFlight().toUpperCase(Locale.ROOT), 0L));
        if (settings.scenario.arrivalPlan() == null || !firstDeparture.isBefore(clock.instant())) {
            return firstDeparture;
        }
        long elapsedDays = Duration.between(firstDeparture, clock.instant()).toDays();
        Instant nextDeparture = firstDeparture.plus(Duration.ofDays(elapsedDays));
        return nextDeparture.isBefore(clock.instant()) ? nextDeparture.plus(Duration.ofDays(1)) : nextDeparture;
    }


    /**
     * Schedules evenly spaced baseline arrivals and seeded traffic waves before merging them into one chronological event stream.
     *
     * @param plan the scaled baseline arrivals and traffic waves
     */
    private void scheduleArrivalPlan(TrafficScenario.ArrivalPlan plan) {
        List<PlannedArrival> arrivals = new ArrayList<>(vehicleProfiles.size());
        for (int index = 0; index < plan.baselineVehicleCount(); index++) {
            long offset = Math.multiplyExact(plan.windowSeconds(), index + 1L)
                    / (plan.baselineVehicleCount() + 1L);
            arrivals.add(new PlannedArrival(start.plusSeconds(offset), null));
        }
        for (TrafficScenario.ArrivalWave wave : plan.waves()) {
            for (int index = 0; index < wave.vehicleCount(); index++) {
                long offset = wave.offsetSeconds() + random.nextLong(wave.durationSeconds());
                arrivals.add(new PlannedArrival(start.plusSeconds(offset), wave.hallCode()));
            }
        }
        arrivals.sort(Comparator.comparing(PlannedArrival::at));
        var batch = JSON.createArrayNode();
        for (int index = 0; index < arrivals.size(); index++) {
            PlannedArrival arrival = arrivals.get(index);
            TrafficVehicleProfile profile = vehicleProfiles.get(index);
            var payload = event("profile", profile.code(), "hall", arrival.hallCode());
            if (store == null) {
                schedule(arrival.at(), EventType.GENERATE_ARRIVAL, payload);
            } else {
                long sequence = nextEventOrder++;
                events.add(new ScheduledEvent(arrival.at(), sequence, EventType.GENERATE_ARRIVAL, payload));
                batch.add(event("sequence", sequence, "type", EventType.GENERATE_ARRIVAL.name(),
                        "at", java.time.LocalDateTime.ofInstant(arrival.at(), java.time.ZoneOffset.UTC)
                                .format(MYSQL_TIME),
                        "payload", payload));
                if (batch.size() == 500 || index + 1 == arrivals.size()) {
                    store.appendInitialEvents(batch.toString());
                    batch.removeAll();
                }
            }
        }
    }

    private static class PlannedArrival {
        private final Instant at;
        private final String hallCode;

        PlannedArrival(Instant at, String hallCode) {
            this.at = at;
            this.hallCode = hallCode;
        }

        Instant at() {
            return at;
        }

        String hallCode() {
            return hallCode;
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
            var entrance = devices.entrance(gate);
            VehicleVisit visit = waitingAtEntrance.get(entrance.authorizedPlate());
            while (visit != null) {
                if (settings.maxOnSite() > 0 && onSite >= settings.maxOnSite()) return;
                long spaceId = parking.findActiveSessionByPlate(visit.plate).spaceId();
                entrance.cross(visit.plate);
                if (settings.maxOnSite() > 0) onSite++;
                waitingAtEntrance.remove(visit.plate);
                VehicleVisit admitted = visit;
                schedule(clock.instant().plusSeconds(admitted.entryTravelSeconds), EventType.VEHICLE_PARKS,
                        event("vehicle", vehicle(admitted), "space", spaceId));
                visit = waitingAtEntrance.get(entrance.authorizedPlate());
            }
        }
    }

    private void park(VehicleVisit visit, long spaceId) {
        if (!devices.space(spaceId).isEnabled()) {
            schedule(clock.instant().plusSeconds(30), EventType.VEHICLE_PARKS,
                    event("vehicle", vehicle(visit), "space", spaceId));
            return;
        }
        Long wrongSpace = visit.wrongParking || visit.accessibleViolation
                ? wrongSpaceFor(visit, spaceId, visit.accessibleViolation) : null;
        if (wrongSpace == null && isOccupiedByAnotherVehicle(visit.plate, spaceId)) {
            schedule(clock.instant().plusSeconds(30), EventType.VEHICLE_PARKS,
                    event("vehicle", vehicle(visit), "space", spaceId));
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
                    .filter(Objects::nonNull).findFirst()
                    .orElseGet(parking::defaultPatrolOfficerId);
            parking.confirmAccessibleSpaceViolation(session.id(), observedSpaceId, officerId, clock.instant());
        }
        if (visit.cameraFault || visit.sensorFault) {
            schedule(clock.instant().plusSeconds(visit.profile.deviceFaultAfterSeconds()), EventType.DEVICE_FAULT,
                    event("vehicle", vehicle(visit), "space", spaceId));
        }
        schedule(clock.instant().plus(visit.stay), EventType.VEHICLE_LEAVES_SPACE,
                event("vehicle", vehicle(visit), "space", observedSpaceId));
    }

    private boolean isOccupiedByAnotherVehicle(String plate, long spaceId) {
        return parking.activeParkingSessions().stream()
                .filter(session -> !session.plate().equals(plate))
                .anyMatch(session -> session.occupiesSpace(spaceId));
    }

    private Long wrongSpaceFor(VehicleVisit visit, long assignedSpaceId, boolean accessibleViolation) {
        var occupied = new HashSet<Long>();
        for (var session : parking.activeParkingSessions()) {
            if (session.status() == ParkingSession.Status.PARKED) occupied.add(session.lastOccupancy().spaceId());
        }
        return parking.parkingLayout().spaces().stream()
                .filter(space -> space.id() != assignedSpaceId && space.vehicleType() == visit.profile.vehicleType())
                .filter(space -> accessibleViolation ? space.accessible() : space.accessible() == visit.profile.needsAccessibleSpace())
                .filter(space -> !visit.profile.needsCharging() || space.hasCharger())
                .filter(space -> !parking.spaceUnavailable(space.id()))
                .filter(space -> !occupied.contains(space.id()))
                .findFirst().map(ParkingSpace::id).orElse(null);
    }

    private void leaveSpace(VehicleVisit visit, long spaceId) {
        if (!devices.space(spaceId).isEnabled()) {
            schedule(clock.instant().plusSeconds(30), EventType.VEHICLE_LEAVES_SPACE,
                    event("vehicle", vehicle(visit), "space", spaceId));
            return;
        }
        devices.checkDeadlines(clock.instant());
        devices.space(spaceId).vehicleDeparts(visit.plate);
        schedule(clock.instant().plusSeconds(settings.travelTime.toSeconds()
                        + (visit.exitDelayed ? visit.profile.exitDelaySeconds() : 0)), EventType.VEHICLE_REACHES_EXIT,
                event("vehicle", vehicle(visit)));
    }

    private void schedulePatrolResponse(long incidentId, Instant at) {
        var incident = parking.securityIncidents().stream().filter(item -> item.id() == incidentId)
                .findFirst().orElseThrow();
        if (incident.status() == tiei.ajp.project.model.SecurityIncident.Status.QUEUED) {
            schedule(at.plusSeconds(30), EventType.PATROL_RESPONSE, event("incident", incidentId));
            return;
        }
        if (incident.assignment() == null || incident.assignment().completedAt() != null) return;
        long officerId = incident.assignment().officerId();
        parking.reportPatrolMessage(incidentId, new PatrolMessage(officerId, PatrolMessage.Type.ARRIVED,
                "Simulated patrol arrived", at));
        parking.reportPatrolMessage(incidentId, new PatrolMessage(officerId, PatrolMessage.Type.DRIVER_NOTIFIED,
                "Simulated driver notified", at));
        schedule(at.plus(Duration.ofMinutes(3)).plusSeconds(1), EventType.DEADLINE_CHECK, event());
    }

    /**
     * Schedules one automatic debit event per billing month at the next month's local midnight.
     *
     * @param month the calendar billing month
     */
    private void scheduleBillingBoundary(YearMonth month) {
        if (!scheduledBillingMonths.add(month)) return;
        Instant boundary = month.plusMonths(1).atDay(1).atStartOfDay(billingZone).toInstant();
        schedule(boundary, EventType.MONTHLY_BILLING, event("month", month.toString()));
    }

    /**
     * Debits each eligible employee account once for visits that ended in the specified billing month.
     *
     * @param month the calendar billing month
     * @param at the scheduled simulation time for the automatic debit
     */
    private void debitCompletedMonthlyBills(YearMonth month, Instant at) {
        parking.parkingSessions().stream()
                .filter(session -> session.exitedAt() != null && session.userId() != null)
                .filter(session -> session.userType() == UserType.AIRPORT_EMPLOYEE
                        || session.userType() == UserType.AIRLINE_STAFF)
                .filter(session -> YearMonth.from(session.exitedAt().atZone(billingZone)).equals(month))
                .map(ParkingSession::userId).distinct()
                .forEach(userId -> parking.debitMonthlyBill(userId, month, at));
    }

    private void leaveAirport(VehicleVisit visit) {
        var exit = devices.exit(visit.exitGate);
        ParkingSession completed = parking.findActiveSessionByPlate(visit.plate);
        if (completed.status() != ParkingSession.Status.PAID) {
            exit.scan(visit.plate);
            var charge = exit.charge().electronicPaymentAtExit();
            if (charge.signum() > 0) {
                exit.payByBankCard(charge);
            } else {
                exit.settleWithoutElectronicPayment();
            }
        }
        exit.cross(visit.plate);
        String profile = visit.profile.code();
        if (settings.repeatVisitProfiles.contains(profile) && !repeatVehicles.containsKey(profile)) {
            repeatVehicles.put(profile, new RepeatVehicle(visit.plate, false));
        }
        if (settings.maxOnSite() > 0) onSite--;
        if (settings.automaticMonthlyBilling
                && (completed.userType() == UserType.AIRPORT_EMPLOYEE
                || completed.userType() == UserType.AIRLINE_STAFF)) {
            scheduleBillingBoundary(YearMonth.from(completed.exitedAt().atZone(billingZone)));
        }
    }

    private void schedule(Instant at, EventType type, JsonNode payload) {
        long order = nextEventOrder++;
        events.add(new ScheduledEvent(at, order, type, payload));
        if (store != null) {
            if (type == EventType.PATROL_RESPONSE)
                store.appendPatrolResponse(order, at, payload.path("incident").asLong());
            else store.appendEvent(order, type.name(), at, payload.toString());
        }
    }

    private enum EventType {
        GENERATE_ARRIVAL, VEHICLE_PARKS, VEHICLE_LEAVES_SPACE, VEHICLE_REACHES_EXIT,
        DEVICE_FAULT, DEVICE_REPAIR, PATROL_RESPONSE, MONTHLY_BILLING, DEADLINE_CHECK
    }

    private void execute(ScheduledEvent scheduled) {
        var data = scheduled.data;
        long space = data.path("space").asLong();
        switch (scheduled.type) {
            case GENERATE_ARRIVAL -> {
                if (data.has("profile")) {
                    generateArrival(profiles.get(data.path("profile").asText()), data.path("hall").asText(null), false);
                } else generateArrival();
            }
            case VEHICLE_PARKS -> park(restoreVehicle(data.path("vehicle")), space);
            case VEHICLE_LEAVES_SPACE -> leaveSpace(restoreVehicle(data.path("vehicle")), space);
            case VEHICLE_REACHES_EXIT -> leaveAirport(restoreVehicle(data.path("vehicle")));
            case DEVICE_FAULT -> {
                var visit = restoreVehicle(data.path("vehicle"));
                var unit = devices.space(space);
                if (visit.cameraFault) unit.fail(SpaceDevice.Component.CAMERA);
                if (visit.sensorFault) unit.fail(SpaceDevice.Component.SENSOR);
                schedule(clock.instant().plusSeconds(visit.profile.deviceFaultDurationSeconds()), EventType.DEVICE_REPAIR, data);
            }
            case DEVICE_REPAIR -> {
                if (data.has("spaces")) {
                    var spaces = new ArrayList<Long>();
                    for (var item : data.path("spaces")) spaces.add(item.asLong());
                    devices.setSpacesEnabled(spaces, true, clock.instant());
                } else {
                    var visit = restoreVehicle(data.path("vehicle"));
                    var unit = devices.space(space);
                    if (visit.cameraFault) unit.repair(SpaceDevice.Component.CAMERA);
                    if (visit.sensorFault) unit.repair(SpaceDevice.Component.SENSOR);
                }
            }
            case PATROL_RESPONSE -> {
                long id = data.path("incident").asLong();
                schedulePatrolResponse(id, clock.instant());
            }
            case MONTHLY_BILLING ->
                    debitCompletedMonthlyBills(YearMonth.parse(data.path("month").asText()), clock.instant());
            case DEADLINE_CHECK -> devices.checkDeadlines(clock.instant());
        }
    }

    private static JsonNode event(Object... values) {
        var json = JSON.createObjectNode();
        for (int i = 0; i < values.length; i += 2) {
            json.set((String) values[i], JSON.valueToTree(values[i + 1]));
        }
        return json;
    }

    private static JsonNode json(String text) {
        try {
            return JSON.readTree(text);
        } catch (java.io.IOException error) {
            throw new java.io.UncheckedIOException(error);
        }
    }

    private static JsonNode vehicle(VehicleVisit visit) {
        return event("plate", visit.plate, "exitGate", visit.exitGate, "stay", visit.stay.toSeconds(),
                "profile", visit.profile.code(), "wrong", visit.wrongParking, "accessible", visit.accessibleViolation,
                "exitDelayed", visit.exitDelayed, "camera", visit.cameraFault, "sensor", visit.sensorFault,
                "entrySeconds", visit.entryTravelSeconds);
    }

    private VehicleVisit restoreVehicle(JsonNode data) {
        return new VehicleVisit(data, Objects.requireNonNull(profiles.get(data.path("profile").asText()),
                "Missing vehicle profile for saved event"));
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
        private final EventType type;
        private final JsonNode data;

        private ScheduledEvent(Instant at, long order, EventType type, JsonNode data) {
            this.at = at;
            this.order = order;
            this.type = type;
            this.data = data;
        }
    }

    private static class VehicleVisit {
        private final String plate;
        private final String exitGate;
        private final Duration stay;
        private final TrafficVehicleProfile profile;
        private final boolean wrongParking;
        private final boolean accessibleViolation;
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
            boolean entryDelayed = occurs(random, profile.entryDelayPercent());
            exitDelayed = occurs(random, profile.exitDelayPercent());
            cameraFault = occurs(random, profile.cameraFaultPercent());
            sensorFault = occurs(random, profile.sensorFaultPercent());
            entryTravelSeconds = defaultTravelSeconds + (entryDelayed ? profile.entryDelaySeconds() : 0);
        }

        private VehicleVisit(JsonNode data, TrafficVehicleProfile profile) {
            this.profile = profile;
            plate = data.path("plate").asText();
            exitGate = data.path("exitGate").asText();
            stay = Duration.ofSeconds(data.path("stay").asLong());
            wrongParking = data.path("wrong").asBoolean();
            accessibleViolation = data.path("accessible").asBoolean();
            exitDelayed = data.path("exitDelayed").asBoolean();
            cameraFault = data.path("camera").asBoolean();
            sensorFault = data.path("sensor").asBoolean();
            entryTravelSeconds = data.path("entrySeconds").asLong();
        }

        private static boolean occurs(Random random, int chancePercent) {
            return chancePercent > 0 && random.nextInt(100) < chancePercent;
        }
    }
}
