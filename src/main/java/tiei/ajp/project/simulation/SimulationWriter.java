/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import tiei.ajp.project.repository.SimulationStore;
import tiei.ajp.project.repository.SimulationStore.WriteBatch;

/**
 * Drains recorded simulation writes on a background thread and commits batches in submission order.
 */
public class SimulationWriter implements AutoCloseable {
    private final ArrayBlockingQueue<PendingWrite> pending = new ArrayBlockingQueue<>(128);
    private final Thread thread;
    private volatile boolean closing;
    private volatile Throwable failure;

    SimulationWriter(SimulationStore store) {
        thread = Thread.ofPlatform().name("simulation-mysql-writer").start(() -> write(store));
    }

    void submit(WriteBatch batch) throws InterruptedException {
        submit(batch, null);
    }

    /**
     * Queues a batch and optionally signals its completion after the database transaction commits.
     *
     * @param batch the pending database writes for one batch
     * @param committed the optional future completed when those writes commit or fail
     * @throws InterruptedException if the caller is interrupted while waiting to enqueue the batch
     */
    void submit(WriteBatch batch, CompletableFuture<Void> committed) throws InterruptedException {
        var write = new PendingWrite(batch, committed);
        while (!pending.offer(write, 50, TimeUnit.MILLISECONDS)) checkFailure();
        checkFailure();
    }

    /**
     * Propagates a background write failure to the simulation thread so the run can recover from committed state.
     */
    void checkFailure() {
        if (failure != null)
            throw new IllegalStateException("MySQL write failed. Reopen the console to resume.", failure);
    }

    /**
     * Combines queued batches into transactions while preserving the order in which events produced them.
     *
     * @param store the store used to commit the simulation writes
     */
    private void write(SimulationStore store) {
        var transaction = new ArrayList<PendingWrite>();
        try {
            while (!closing || !pending.isEmpty()) {
                var first = pending.poll(50, TimeUnit.MILLISECONDS);
                if (first == null) continue;
                transaction.add(first);
                var next = pending.poll(8, TimeUnit.MILLISECONDS);
                if (next != null) transaction.add(next);
                pending.drainTo(transaction, 8 - transaction.size());
                store.writeBatches(transaction.stream().map(PendingWrite::batch).toList());
                transaction.forEach(write -> write.finish(null));
                transaction.clear();
            }
        } catch (InterruptedException | RuntimeException | Error error) {
            failure = error;
            pending.drainTo(transaction);
            transaction.forEach(write -> write.finish(error));
        }
    }

    private record PendingWrite(WriteBatch batch, CompletableFuture<Void> committed) {
        void finish(Throwable error) {
            if (committed == null) return;
            if (error == null) committed.complete(null);
            else committed.completeExceptionally(error);
        }
    }

    /**
     * Waits for the writer to finish processing accepted batches and preserves the caller's interrupt status.
     */
    @Override
    public void close() {
        closing = true;
        boolean interrupted = false;
        for (; ; ) {
            try {
                thread.join();
                break;
            } catch (InterruptedException error) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }
}
