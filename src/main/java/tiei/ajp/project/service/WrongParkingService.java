/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import tiei.ajp.project.model.Fine;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.PatrolAssignment;
import tiei.ajp.project.model.PatrolMessage;
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.repository.SecurityIncidentRepository;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Handles wrong-parking incidents, the patrol queue, and fines for the parking service.
 */
public class WrongParkingService {
    private final SecurityIncidentRepository incidents;
    private final List<PatrolOfficer> officers;
    private final Duration gracePeriod;
    private final BigDecimal fineAmount;

    WrongParkingService(SecurityIncidentRepository incidents, List<PatrolOfficer> officers,
                        Duration gracePeriod, BigDecimal fineAmount) {
        if (gracePeriod.isNegative() || gracePeriod.isZero() || fineAmount.signum() < 0) {
            throw new IllegalArgumentException("Grace period must be positive and fine cannot be negative");
        }
        this.incidents = incidents;
        this.officers = List.copyOf(officers);
        this.gracePeriod = gracePeriod;
        this.fineAmount = fineAmount;
    }

    /**
     * Opens or updates an incident for a reported wrong-space occupancy.
     *
     * @param session the parking session
     * @param spaceId the parking space ID
     * @param at      the timestamp of the event or operation
     */
    void observeWrongParking(ParkingSession session, long spaceId, Instant at) {
        SecurityIncident incident = openIncident(session.id());
        if (incident == null) {
            incident = new SecurityIncident(incidents.nextId(), session.id(), session.spaceId(), spaceId, at);
        } else {
            incident.observeAnotherWrongSpace(spaceId);
            checkDeadline(incident, at);
        }
        incidents.save(incident);
        dispatch(at);
    }

    /**
     * Checks the move deadline on the session's open incident.
     *
     * @param sessionId the parking session ID
     * @param at        the timestamp of the event or operation
     */
    void checkDeadline(long sessionId, Instant at) {
        SecurityIncident incident = openIncident(sessionId);
        if (incident != null) {
            checkDeadline(incident, at);
        }
    }

    /**
     * Issues a fine when the move deadline has passed and automatic fines are allowed.
     *
     * @param incident the security incident
     * @param at       the timestamp of the event or operation
     */
    private void checkDeadline(SecurityIncident incident, Instant at) {
        // Leaving at the deadline counts as on time. Deadline checks and device events use the same simulated clock.
        if (incident.fine() == null && incident.allowsAutomaticFine() && at.isAfter(incident.moveDeadline())) {
            incident.issueFine(Fine.Reason.MOVE_DEADLINE_EXCEEDED, fineAmount, at);
            incidents.save(incident);
        }
    }

    /**
     * Saves the patrol report and dispatches any waiting incidents when an officer becomes available.
     *
     * @param incidentId the security incident ID
     * @param message    the patrol report
     */
    void report(long incidentId, PatrolMessage message) {
        SecurityIncident incident = requireIncident(incidentId);
        incident.report(message, gracePeriod);
        incidents.save(incident);
        dispatch(message.sentAt());
    }

    /**
     * Handles an unresolved incident when the vehicle reaches the exit.
     *
     * @param sessionId the parking session ID
     * @param at        the timestamp of the event or operation
     */
    void onExitArrival(long sessionId, Instant at) {
        SecurityIncident incident = openIncident(sessionId);
        if (incident != null && incident.fine() == null && incident.allowsAutomaticFine()) {
            incident.issueFine(Fine.Reason.EXIT_WITHOUT_CORRECTION, fineAmount, at);
        }
        close(sessionId, false, at);
    }

    /**
     * Closes the open incident and makes its officer available for dispatch.
     *
     * @param sessionId the parking session ID
     * @param corrected whether the vehicle returned to its assigned space
     * @param at        the timestamp of the event or operation
     */
    void close(long sessionId, boolean corrected, Instant at) {
        SecurityIncident incident = openIncident(sessionId);
        if (incident != null) {
            incident.close(corrected, at);
            incidents.save(incident);
            dispatch(at);
        }
    }

    /**
     * Marks an incident for manual occupancy review.
     *
     * @param incidentId the security incident ID
     */
    void requestReview(long incidentId) {
        SecurityIncident incident = requireIncident(incidentId);
        incident.requestReview();
        incidents.save(incident);
    }

    /**
     * Saves the outcome of an occupancy review and checks the dispatch queue.
     *
     * @param incidentId the security incident ID
     * @param upholdFine whether the review confirms that a fine is due
     * @param at         the timestamp of the event or operation
     */
    void completeReview(long incidentId, boolean upholdFine, Instant at) {
        SecurityIncident incident = requireIncident(incidentId);
        incident.completeReview(upholdFine, fineAmount, at);
        incidents.save(incident);
        dispatch(at);
    }

    /**
     * Checks for pending manual reviews for the session.
     *
     * @param sessionId the parking session ID
     * @return whether a review still blocks settlement
     */
    boolean needsReview(long sessionId) {
        return incidents.findAll().stream().anyMatch(incident -> incident.sessionId() == sessionId
                && incident.status() == SecurityIncident.Status.REVIEW_REQUIRED);
    }

    /**
     * Lists recorded incidents, including closed ones.
     *
     * @return the incidents from the repository
     */
    List<SecurityIncident> allIncidents() {
        return incidents.findAll();
    }

    /**
     * Adds the fines issued for the session.
     *
     * @param sessionId the parking session ID
     * @return the total amount, or zero when there are no fines
     */
    BigDecimal fineTotal(long sessionId) {
        return fines(sessionId).stream().map(Fine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    List<Fine> fines(long sessionId) {
        return incidents.findAll().stream()
                .filter(incident -> incident.sessionId() == sessionId && incident.fine() != null)
                .map(SecurityIncident::fine)
                .toList();
    }

    /**
     * Finds the session's current open incident.
     *
     * @param sessionId the parking session ID
     * @return the open incident, or {@code null} if there is none
     */
    private SecurityIncident openIncident(long sessionId) {
        return incidents.findAll().stream()
                .filter(incident -> incident.sessionId() == sessionId && incident.isOpen())
                .findFirst().orElse(null);
    }

    /**
     * Looks up a security incident by its identifier.
     *
     * @param incidentId the security incident ID
     * @return the matching incident
     */
    private SecurityIncident requireIncident(long incidentId) {
        return incidents.findAll().stream().filter(incident -> incident.id() == incidentId)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown incident: " + incidentId));
    }

    /**
     * Assigns queued incidents to available officers in detection order.
     *
     * @param at the timestamp of the event or operation
     */
    private void dispatch(Instant at) {
        List<SecurityIncident> current = incidents.findAll();
        Set<Long> busyOfficers = new HashSet<>();
        for (SecurityIncident incident : current) {
            PatrolAssignment assignment = incident.assignment();
            if (assignment != null && assignment.completedAt() == null) {
                busyOfficers.add(assignment.officerId());
            }
        }

        List<SecurityIncident> queue = current.stream()
                .filter(incident -> incident.status() == SecurityIncident.Status.QUEUED && !incident.detectedAt().isAfter(at))
                .sorted(Comparator.comparing(SecurityIncident::detectedAt).thenComparingLong(SecurityIncident::id))
                .toList();
        int nextIncident = 0;
        for (PatrolOfficer officer : officers) {
            if (nextIncident == queue.size()) {
                break;
            }
            if (busyOfficers.add(officer.id())) {
                SecurityIncident incident = queue.get(nextIncident++);
                incident.assign(officer.id(), at);
                incidents.save(incident);
            }
        }
    }
}
