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

/**
 * Coordinates preparation, playback and recovery of automatic traffic runs for the desktop console.
 */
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

    /**
     * Returns the playback time while a run is active and the offset wall clock while the console is idle.
     *
     * @return the simulation playback time or the offset idle time
     */
    public Instant now() {
        var run = current;
        return run == null ? idleClock.instant() : run.playbackTime();
    }

    /**
     * Aligns the console clock to saved progress and makes an unfinished automatic run available for resumption.
     *
     * @param run the unfinished run loaded from storage
     */
    public void restore(Run run) {
        setTime(run.at());
        if ("Automatic traffic".equals(run.name())) {
            saved = run;
            parking.resumeAutomaticRun();
        }
    }

    /**
     * Returns the unfinished automatic run offered for resumption, if one was restored.
     *
     * @return the unfinished run available for resumption, or {@code null}
     */
    public Run savedRun() {
        return saved;
    }

    /**
     * Indicates that the application is preparing or playing an automatic run.
     *
     * @return {@code true} while a run is being prepared or played
     */
    public boolean running() {
        return starting || current != null;
    }

    /**
     * Indicates that a start or resume operation is preparing the simulation.
     *
     * @return {@code true} while the run is being prepared
     */
    public boolean preparing() {
        return starting;
    }

    public boolean usesSimulationTime() {
        return latest != null;
    }

    /**
     * Indicates that a failed persistent run requires the console to reopen before continuing.
     *
     * @return {@code true} after a persistent playback failure requires reopening the console
     */
    public boolean recoveryRequired() {
        return recoveryRequired;
    }

    public boolean allowsPatrolActions() {
        return !starting && !recoveryRequired;
    }

    /**
     * Submits a patrol action scoped to the selected run. During playback the event thread executes it in simulation order.
     *
     * @param runId the simulation run identifier
     * @param action the patrol operation receiving the effective simulation time
     * @return a future that completes after the action succeeds or fails
     */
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

    /**
     * Marks the run transition before background preparation begins.
     */
    public void startPreparing() {
        starting = true;
    }

    /**
     * Prepares a new run, resumes a saved run with its recorded settings, or replaces that saved run.
     *
     * @param restart whether to replace the saved run
     * @param defaults supplies settings for a new or replacement run
     * @return the simulation and the starting point for its entry display
     * @throws StartFailure if the requested transition conflicts with the current parking state
     */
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

    /**
     * Publishes the prepared simulation as the current run and clears the resume selection.
     *
     * @param run the prepared run to publish
     */
    public void start(PreparedRun run) {
        current = run.simulation();
        latest = current;
        saved = null;
        starting = false;
    }

    /**
     * Plays the prepared simulation and flags persistent failures for recovery.
     *
     * @param run the prepared run to execute
     * @return {@code true} if the generated traffic completed its visits
     * @throws InterruptedException if the simulation is interrupted during playback
     */
    public boolean play(PreparedRun run) throws InterruptedException {
        try {
            return run.simulation().runAtConfiguredSpeed();
        } catch (RuntimeException error) {
            if (store != null) recoveryRequired = true;
            throw error;
        }
    }

    /**
     * Clears the current playback and anchors the idle clock at the last processed simulation time.
     */
    public void finish() {
        var run = current;
        if (run != null) setTime(run.currentTime());
        current = null;
        starting = false;
    }

    private void setTime(Instant at) {
        idleClock = Clock.offset(Clock.systemUTC(), Duration.between(Instant.now(), at));
    }

    /**
     * Identifies run preparation failures that the user interface can translate.
     */
    public enum StartProblem { NO_SAVED_RUN, ACTIVE_VISITS }

    /**
     * Carries the reason a requested run could not be prepared.
     */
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

    /**
     * Pairs a prepared simulation with the first entry request ID considered by the run view.
     *
     * @param simulation the prepared traffic simulation
     * @param firstEntryId the first request ID used to scope rows to this run
     */
    public record PreparedRun(TrafficSimulation simulation, long firstEntryId) {}
}
