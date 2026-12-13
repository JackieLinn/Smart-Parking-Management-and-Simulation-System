/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import java.time.Instant;
import java.util.List;

/**
 * Stores scheduled events, checkpoints and ordered simulation writes.
 */
public interface SimulationStore extends ParkingTransactions {
    /**
     * Cancels the saved run being replaced by a new simulation.
     *
     * @param runId the simulation run identifier
     */
    void cancelUnfinishedRun(long runId);

    /**
     * Loads the saved vehicle payloads for entrance requests that have yet to cross the gate.
     *
     * @return the stored JSON vehicle payloads for the entrance queue
     */
    List<String> waitingPlans();

    /**
     * Loads unprocessed events in scheduled time and sequence order.
     *
     * @return the pending events ordered by simulation time and sequence
     */
    List<Event> pendingEvents();

    /**
     * Returns the next available sequence for events scheduled after recovery.
     *
     * @return the next event sequence available for scheduling
     */
    long nextEvent();

    /**
     * Persists a scheduled event and the JSON arguments required to execute it.
     *
     * @param sequence the ordered identifier for the event
     * @param type the scheduler's event type
     * @param at the simulated time at which the event is due
     * @param payload the serialized data needed to process or restore the event
     */
    void appendEvent(long sequence, String type, Instant at, String payload);

    /**
     * Stores a JSON batch of initial events for the arrival schedule.
     *
     * @param events the initial event records as a JSON array
     */
    void appendInitialEvents(String events);

    /**
     * Schedules a patrol response and links it to the persisted incident.
     *
     * @param sequence the ordered identifier for the event
     * @param at the simulated time for the patrol response
     * @param incident the wrong-parking incident identifier
     */
    void appendPatrolResponse(long sequence, Instant at, long incident);

    /**
     * Marks the event sequences supplied in the JSON array as completed.
     *
     * @param sequences the completed event sequence numbers as a JSON array
     */
    void completeEvents(String sequences);

    /**
     * Saves the vehicle payload used to resume a waiting or assigned entrance request.
     *
     * @param request the stored entrance request identifier
     * @param payload the JSON vehicle state required to resume the request
     */
    void waitingPlan(long request, String payload);

    /**
     * Updates the run's latest committed event time, generator progress and generated vehicle count.
     *
     * @param state the latest serialized generator progress
     * @param at the last processed simulation time
     * @param generated the number of arrivals generated for the run
     */
    void saveProgress(String state, Instant at, int generated);

    /**
     * Records a historical progress snapshot for the run.
     *
     * @param sequence the completed-event count used to identify the checkpoint
     * @param at the simulated time represented by the checkpoint
     * @param payload the serialized progress state
     */
    void checkpoint(long sequence, Instant at, String payload);

    /**
     * Saves the run status and final position reached by the scheduler.
     *
     * @param status the resulting run status
     * @param at the latest simulation time reached
     * @param generated the number of arrivals generated for the run
     */
    void updateRun(String status, Instant at, int generated);

    /**
     * Captures database writes produced by the action as a batch for later execution.
     *
     * @param action the operation to execute
     * @return the captured writes in the order they were issued
     */
    WriteBatch recordWrites(Runnable action);

    /**
     * Applies captured writes in submission order within a transaction.
     *
     * @param batches the captured write batches in submission order
     */
    void writeBatches(List<WriteBatch> batches);

    /**
     * A group of pending writes captured by a storage implementation.
     */
    interface WriteBatch {
    }

    /**
     * Represents the saved configuration and latest progress of an unfinished run.
     */
    public static class Run {
        private final long id;
        private final String name;
        private final Instant at;
        private final String layoutHash;
        private final String config;
        private final String progress;
        private final String pricing;

        public Run(long id, String name, Instant at, String layoutHash, String config, String progress, String pricing) {
            this.id = id;
            this.name = name;
            this.at = at;
            this.layoutHash = layoutHash;
            this.config = config;
            this.progress = progress;
            this.pricing = pricing;
        }

        public long id() {
            return id;
        }

        public String name() {
            return name;
        }

        public Instant at() {
            return at;
        }

        String layoutHash() {
            return layoutHash;
        }

        public String config() {
            return config;
        }

        public String progress() {
            return progress;
        }

        String pricing() {
            return pricing;
        }
    }

    /**
     * Represents one scheduled event and the payload required to execute it.
     */
    public static class Event {
        private final long sequence;
        private final String type;
        private final Instant at;
        private final String payload;

        public Event(long sequence, String type, Instant at, String payload) {
            this.sequence = sequence;
            this.type = type;
            this.at = at;
            this.payload = payload;
        }

        public long sequence() {
            return sequence;
        }

        public String type() {
            return type;
        }

        public Instant at() {
            return at;
        }

        public String payload() {
            return payload;
        }
    }
}
