/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import tiei.ajp.project.model.SecurityIncident;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class InMemorySecurityIncidentRepository implements SecurityIncidentRepository {
    private final Map<Long, SecurityIncident> incidents = new LinkedHashMap<>();
    private long nextId = 1L;

    /**
     * Allocates the next sequential incident identifier.
     *
     * @return the next incident ID
     */
    @Override
    public long nextId() {
        return nextId++;
    }

    /**
     * Stores the incident in memory under its ID.
     *
     * @param incident the security incident
     */
    @Override
    public void save(SecurityIncident incident) {
        incidents.put(incident.id(), incident);
    }

    /**
     * Takes a snapshot of stored incidents in insertion order.
     *
     * @return an unmodifiable list of stored incidents
     */
    @Override
    public List<SecurityIncident> findAll() {
        return List.copyOf(incidents.values());
    }
}
