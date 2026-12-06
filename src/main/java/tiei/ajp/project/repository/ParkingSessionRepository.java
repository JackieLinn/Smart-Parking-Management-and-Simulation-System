/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import tiei.ajp.project.model.ParkingSession;

import java.util.List;
import java.util.Optional;

/**
 * Defines how the service saves and retrieves parking sessions.
 */
public interface ParkingSessionRepository {
    /**
     * Reserves the next identifier for a new parking session.
     *
     * @return the next session ID
     */
    long nextId();

    /**
     * Stores a parking session by its ID, replacing the stored session if present.
     *
     * @param session the parking session
     */
    void save(ParkingSession session);

    /**
     * Looks up a parking session by ID.
     *
     * @param sessionId the parking session ID
     * @return the stored session, or an empty optional if it is absent
     */
    Optional<ParkingSession> findById(long sessionId);

    /**
     * Lists the parking sessions held by the repository.
     *
     * @return the stored parking sessions
     */
    List<ParkingSession> findAll();
}
