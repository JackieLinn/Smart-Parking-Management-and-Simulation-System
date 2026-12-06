/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import tiei.ajp.project.model.SecurityIncident;

import java.util.List;

/**
 * Stores wrong-parking incidents with their patrol assignments, reports, and fines.
 */
public interface SecurityIncidentRepository {
    /**
     * Reserves the next identifier for a new incident.
     *
     * @return the next incident ID
     */
    long nextId();

    /**
     * Stores an incident by its ID, replacing the stored incident if present.
     *
     * @param incident the security incident
     */
    void save(SecurityIncident incident);

    /**
     * Lists the incidents held by the repository.
     *
     * @return the stored security incidents
     */
    List<SecurityIncident> findAll();
}
