/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import java.util.function.Supplier;

/**
 * Runs business operations in the same transaction as their persistence.
 */
public interface ParkingTransactions {
    /**
     * Executes the action within a database transaction and returns its result.
     *
     * @param <T> the type returned by the operation
     * @param action the operation to execute
     * @return the value returned by the action
     */
    <T> T transaction(Supplier<T> action);

    /**
     * Reports whether the current work is already inside a transaction boundary.
     *
     * @return {@code true} when the current work already has a transaction boundary
     */
    boolean inTransaction();
}
