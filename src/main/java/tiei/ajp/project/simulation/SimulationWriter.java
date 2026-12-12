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

    void submit(WriteBatch batch, CompletableFuture<Void> committed) throws InterruptedException {
        var write = new PendingWrite(batch, committed);
        while (!pending.offer(write, 50, TimeUnit.MILLISECONDS)) checkFailure();
        checkFailure();
    }

    void checkFailure() {
        if (failure != null)
            throw new IllegalStateException("MySQL write failed. Reopen the console to resume.", failure);
    }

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
