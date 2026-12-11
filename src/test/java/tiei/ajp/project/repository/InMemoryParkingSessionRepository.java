/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import tiei.ajp.project.model.ParkingSession;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Stores sessions by ID in memory. Each repository instance starts empty.
 */
public class InMemoryParkingSessionRepository implements ParkingSessionRepository {
    private final Map<Long, ParkingSession> sessions = new HashMap<>();
    private long nextId = 1L;

    /**
     * Allocates the next sequential session identifier.
     *
     * @return the next session ID
     */
    @Override
    public long nextId() {
        return nextId++;
    }

    /**
     * Stores the session in memory under its ID.
     *
     * @param session the parking session
     */
    @Override
    public void save(ParkingSession session) {
        sessions.put(session.id(), session);
    }

    /**
     * Looks up the session in memory.
     *
     * @param sessionId the parking session ID
     * @return the stored session, or an empty optional if it is absent
     */
    @Override
    public Optional<ParkingSession> findById(long sessionId) {
        return Optional.ofNullable(sessions.get(sessionId));
    }

    /**
     * Takes a snapshot of the stored session entries.
     *
     * @return an unmodifiable list of stored sessions
     */
    @Override
    public List<ParkingSession> findAll() {
        return List.copyOf(sessions.values());
    }
}
