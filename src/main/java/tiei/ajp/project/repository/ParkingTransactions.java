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
    <T> T transaction(Supplier<T> action);

    boolean inTransaction();
}
