/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.application;

import java.time.Instant;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import tiei.ajp.project.model.EntryQueueRequest;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.repository.FlightSchedule;
import tiei.ajp.project.repository.SimulationStore;
import tiei.ajp.project.repository.SimulationStore.Run;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.simulation.ParkingSimulation;
import tiei.ajp.project.simulation.SimulationClock;
import tiei.ajp.project.simulation.TrafficSettings;
import tiei.ajp.project.simulation.TrafficSimulation;

public class TrafficRunService {
    private final ParkingService parking;
    private final SimulationClock clock;
    private final ParkingSimulation devices;
    private final FlightSchedule timetable;
    private final SimulationStore store;
    private volatile Clock idleClock = Clock.systemUTC();
    private volatile TrafficSimulation current;
    private volatile TrafficSimulation latest;
    private volatile boolean starting;
    private volatile boolean recoveryRequired;
    private volatile Run saved;

    public TrafficRunService(ParkingService parking, SimulationClock clock, ParkingSimulation devices,
                             FlightSchedule timetable, SimulationStore store) {
        this.timetable = timetable;
        this.store = store;
        this.parking = parking;
        this.clock = clock;
        this.devices = devices;
    }

    public Instant now() {
        var run = current;
        return run == null ? idleClock.instant() : run.playbackTime();
    }

    public void restore(Run run) {
        setTime(run.at());
        if ("Automatic traffic".equals(run.name())) {
            saved = run;
            parking.resumeAutomaticRun();
        }
    }

    public Run savedRun() {
        return saved;
    }

    public boolean running() {
        return starting || current != null;
    }

    public boolean preparing() {
        return starting;
    }

    public boolean usesSimulationTime() {
        return latest != null;
    }

    public boolean recoveryRequired() {
        return recoveryRequired;
    }

    public boolean allowsPatrolActions() {
        return !starting && !recoveryRequired;
    }

    public CompletableFuture<Void> submitPatrolAction(long runId, Consumer<Instant> action) {
        Consumer<Instant> checked = at -> {
            if (!allowsPatrolActions() || runId != parking.runId()) {
                throw new IllegalArgumentException("The selected alert or vehicle belongs to a different run");
            }
            action.accept(at);
        };
        var automatic = current;
        if (automatic != null) return automatic.submitPatrolAction(checked);
        return CompletableFuture.runAsync(() -> {
            synchronized (parking) {
                if (current != null) throw new IllegalArgumentException("The simulation state has changed; refresh the selection");
                var paused = saved;
                checked.accept(paused == null ? now() : paused.at());
            }
        }, command -> Thread.startVirtualThread(command));
    }

    public void startPreparing() {
        starting = true;
    }

    public PreparedRun prepare(boolean restart, Supplier<TrafficSettings> defaults) {
        var saved = this.saved;
        if (restart && saved == null) throw new StartFailure(StartProblem.NO_SAVED_RUN);
        long firstEntry;
        synchronized (parking) {
            var existing = parking.entryQueueRequests();
            if (saved == null && (parking.parkingSessions().stream()
                    .anyMatch(session -> session.status() != ParkingSession.Status.EXITED)
                    || existing.stream().anyMatch(EntryQueueRequest::waiting))) {
                throw new StartFailure(StartProblem.ACTIVE_VISITS);
            }
            firstEntry = store != null || existing.isEmpty() ? 1 : existing.getLast().id() + 1;
        }
        TrafficSettings settings = saved == null || restart ? defaults.get() : TrafficSettings.fromSnapshot(saved.config());
        clock.setTimeScale(settings.timeScale());
        Instant start = timetable == null ? now() : timetable.firstFlightDay();
        var simulation = new TrafficSimulation(parking.parkingLayout(), parking, start, settings, clock, devices, store,
                restart ? null : saved, restart ? saved : null);
        return new PreparedRun(simulation, firstEntry);
    }

    public void start(PreparedRun run) {
        current = run.simulation();
        latest = current;
        saved = null;
        starting = false;
    }

    public boolean play(PreparedRun run) throws InterruptedException {
        try {
            return run.simulation().runAtConfiguredSpeed();
        } catch (RuntimeException error) {
            if (store != null) recoveryRequired = true;
            throw error;
        }
    }

    public void finish() {
        var run = current;
        if (run != null) setTime(run.currentTime());
        current = null;
        starting = false;
    }

    private void setTime(Instant at) {
        idleClock = Clock.offset(Clock.systemUTC(), Duration.between(Instant.now(), at));
    }

    public enum StartProblem { NO_SAVED_RUN, ACTIVE_VISITS }

    public static class StartFailure extends IllegalStateException {
        private final StartProblem problem;

        StartFailure(StartProblem problem) {
            super(problem.name());
            this.problem = problem;
        }

        public StartProblem problem() {
            return problem;
        }
    }

    public record PreparedRun(TrafficSimulation simulation, long firstEntryId) {}
}
