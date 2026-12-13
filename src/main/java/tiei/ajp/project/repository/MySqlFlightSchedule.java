/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tiei.ajp.project.utils.Jdbc;

/**
 * Loads and resolves the airport timetable once for the console.
 */
public class MySqlFlightSchedule implements FlightSchedule {
    private final ZoneId zone;
    private final List<Flight> flights;
    private final Map<LocalDate, List<Flight>> flightsByDay = new HashMap<>();
    private final Map<String, Long> flightIds = new HashMap<>();

    MySqlFlightSchedule(ParkingSql sql, long airport, ZoneId zone) {
        this.zone = zone;
        flights = List.copyOf(sql.flights(airport, row -> new Flight(row.getLong("flight_id"),
                row.getString("flight_number"), row.getString("flight_direction"),
                row.getObject("service_date", LocalDate.class), Jdbc.instant(row, "scheduled_at"),
                row.getString("hall_code"), row.getString("airline_code"))));
        for (Flight flight : flights) {
            flightsByDay.computeIfAbsent(flight.day(), ignored -> new ArrayList<>()).add(flight);
            flightIds.put(flight.day() + ":" + flight.direction() + ":" + flight.number(), flight.id());
        }
    }

    boolean isEmpty() {
        return flights.isEmpty();
    }

    @Override
    public Instant firstFlightDay() {
        LocalDate first = flights.stream().map(Flight::day).min(LocalDate::compareTo).orElseThrow();
        return first.atStartOfDay(zone).toInstant();
    }

    /**
     * Resolves simulated flight trips against the imported timetable.
     *
     * @param number the requested flight number
     * @param direction the requested flight direction
     * @param airline the requested airline code
     * @param at the simulation time used for the local service day and closest-flight lookup
     * @return the exact flight when found, otherwise the closest match for the selected day and filters
     * @throws IllegalArgumentException if no matching flight exists for the requested local day
     */
    @Override
    public Flight flight(String number, String direction, String airline, Instant at) {
        var day = at.atZone(zone).toLocalDate();
        var daily = flightsByDay.getOrDefault(day, List.of());
        for (Flight flight : daily) {
            if (flight.number().equals(number) && flight.direction().equals(direction)) return flight;
        }
        Flight best = null;
        long difference = Long.MAX_VALUE;
        for (Flight flight : daily) {
            if (direction != null && !flight.direction().equals(direction)) continue;
            if (airline != null && !flight.airline().equals(airline)) continue;
            long seconds = Math.abs(Duration.between(at, flight.at()).getSeconds());
            if (seconds < difference) {
                best = flight;
                difference = seconds;
            }
        }
        if (best == null) throw new IllegalArgumentException("No matching MySQL flight on " + day);
        return best;
    }

    Long flightId(String number, String direction, Instant at) {
        if (number == null) return null;
        Long id = flightIds.get(at.atZone(zone).toLocalDate() + ":" + direction + ":" + number);
        return id == null ? flight(number, direction, null, at).id() : id;
    }

}
