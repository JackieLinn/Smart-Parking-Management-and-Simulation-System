/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import java.time.Instant;
import java.util.List;
import java.util.function.LongFunction;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import tiei.ajp.project.utils.Jdbc;

import static tiei.ajp.project.repository.ParkingDatabase.sha256;
import static tiei.ajp.project.repository.ParkingDatabase.values;

/**
 * Stores the event schedule using the same JDBC transaction as the associated parking records.
 */
public class MySqlSimulationStore implements SimulationStore {
    private final Jdbc jdbc;
    private final ParkingSql sql;
    private final long airport;
    private final LongSupplier runId;
    private final LongFunction<Object> requestKey;
    private final LongFunction<Object> incidentKey;

    MySqlSimulationStore(Jdbc jdbc, ParkingSql sql, long airport, LongSupplier runId,
                         LongFunction<Object> requestKey, LongFunction<Object> incidentKey) {
        this.jdbc = jdbc;
        this.sql = sql;
        this.airport = airport;
        this.runId = runId;
        this.requestKey = requestKey;
        this.incidentKey = incidentKey;
    }

    @Override
    public <T> T transaction(Supplier<T> action) {
        return jdbc.transaction(action);
    }

    @Override
    public boolean inTransaction() {
        return jdbc.inTransaction();
    }

    @Override
    public WriteBatch recordWrites(Runnable action) {
        return new RecordedWrites(jdbc.recordWrites(action));
    }

    @Override
    public void writeBatches(List<WriteBatch> batches) {
        jdbc.writeBatches(batches.stream().map(batch -> ((RecordedWrites) batch).writes()).toList());
    }

    private record RecordedWrites(Jdbc.WriteBatch writes) implements WriteBatch {
    }

    @Override
    public void cancelUnfinishedRun(long runId) {
        if (runId != this.runId.getAsLong() || sql.cancelRun(runId, airport) != 1) {
            throw new IllegalStateException("This simulation is no longer available to restart");
        }
    }

    @Override
    public void appendEvent(long sequence, String type, Instant at, String payload) {
        sql.simulationEvents(values("run_id", runId.getAsLong(), "event_sequence", sequence, "event_type", type,
                "scheduled_at", at, "event_status", "PENDING", "event_payload", payload));
    }

    @Override
    public void appendInitialEvents(String events) {
        sql.initialEvents(runId.getAsLong(), events);
    }

    @Override
    public void completeEvents(String sequences) {
        sql.completeEvents(runId.getAsLong(), sequences);
    }

    @Override
    public long nextEvent() {
        return sql.maxEvent(runId.getAsLong(), row -> row.getLong("seq")).getFirst() + 1;
    }

    @Override
    public void appendPatrolResponse(long sequence, Instant at, long incident) {
        sql.patrolResponse(values("run", runId.getAsLong(), "sequence", sequence, "at", at,
                "incident", incidentKey.apply(incident)));
    }

    @Override
    public List<Event> pendingEvents() {
        return sql.pendingEvents(runId.getAsLong(), row -> new Event(row.getLong("event_sequence"), row.getString("event_type"),
                Jdbc.instant(row, "scheduled_at"), row.getString("event_payload")));
    }

    @Override
    public void checkpoint(long sequence, Instant at, String payload) {
        sql.simulationCheckpoints(values("run_id", runId.getAsLong(), "checkpoint_sequence", sequence,
                "last_completed_event_sequence", sequence, "simulation_time", at, "state_schema_version", 1,
                "state_payload", payload, "payload_sha256", sha256(payload)));
    }

    @Override
    public void saveProgress(String state, Instant at, int generated) {
        sql.saveProgress(values("run", runId.getAsLong(), "state", state, "at", at, "generated", generated));
    }

    @Override
    public void waitingPlan(long request, String payload) {
        sql.setWaitingPlan(requestKey.apply(request), payload);
    }

    @Override
    public List<String> waitingPlans() {
        return sql.waitingPlans(runId.getAsLong(), row -> row.getString(1));
    }

    @Override
    public void updateRun(String status, Instant at, int generated) {
        sql.runState(values("status", status, "at", at, "finished", status.equals("RUNNING") ? null : Instant.now(),
                "generated_vehicle_count", generated, "id", runId.getAsLong()));
    }
}
