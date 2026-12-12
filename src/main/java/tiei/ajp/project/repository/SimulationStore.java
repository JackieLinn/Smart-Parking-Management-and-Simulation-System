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
    void cancelUnfinishedRun(long runId);

    List<String> waitingPlans();

    List<Event> pendingEvents();

    long nextEvent();

    void appendEvent(long sequence, String type, Instant at, String payload);

    void appendInitialEvents(String events);

    void appendPatrolResponse(long sequence, Instant at, long incident);

    void completeEvents(String sequences);

    void waitingPlan(long request, String payload);

    void saveProgress(String state, Instant at, int generated);

    void checkpoint(long sequence, Instant at, String payload);

    void updateRun(String status, Instant at, int generated);

    WriteBatch recordWrites(Runnable action);

    void writeBatches(List<WriteBatch> batches);

    /**
     * A group of pending writes captured by a storage implementation.
     */
    interface WriteBatch {
    }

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
