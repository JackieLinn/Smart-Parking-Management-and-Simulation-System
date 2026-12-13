/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Resolves flight information used during vehicle entry.
 */
public interface FlightSchedule {
    /**
     * Returns local midnight on the first imported flight day as an instant.
     *
     * @return the instant of local midnight on the earliest imported flight date
     */
    Instant firstFlightDay();

    /**
     * Resolves a flight for the requested reference and simulation time.
     *
     * @param number the requested flight number
     * @param direction the requested flight direction
     * @param airline the requested airline code
     * @param at the simulated time used to select the flight day and nearest flight
     * @return the flight selected by the schedule implementation
     */
    Flight flight(String number, String direction, String airline, Instant at);

    /**
     * Represents a scheduled airport arrival or departure and the hall it serves.
     */
    public static class Flight {
        private final long id;
        private final String number;
        private final String direction;
        private final LocalDate day;
        private final Instant at;
        private final String hall;
        private final String airline;

        public Flight(long id, String number, String direction, LocalDate day, Instant at, String hall, String airline) {
            this.id = id;
            this.number = number;
            this.direction = direction;
            this.day = day;
            this.at = at;
            this.hall = hall;
            this.airline = airline;
        }

        public long id() {
            return id;
        }

        public String number() {
            return number;
        }

        public String direction() {
            return direction;
        }

        public LocalDate day() {
            return day;
        }

        public Instant at() {
            return at;
        }

        public String hall() {
            return hall;
        }

        public String airline() {
            return airline;
        }
    }
}
