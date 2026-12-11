/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

import tiei.ajp.project.model.ParkingSession;

import java.util.List;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LongSummaryStatistics;
import java.util.Map;
import java.util.Objects;

/**
 * Calculates parking starts, travel times, and hourly occupancy over a half-open interval using actual
 * parking spaces.
 */
public class OccupancyReport {
    private final Map<String, Long> parkingStarts;
    private final Map<String, Long> hallVisits;
    private final Map<Integer, Double> hourlyOccupancy;
    private final double averageInMinutes;
    private final double averageOutMinutes;

    OccupancyReport(Map<String, Long> parkingStarts, Map<String, Long> hallVisits, Map<Integer, Double> hourlyOccupancy,
                    double averageInMinutes, double averageOutMinutes) {
        this.parkingStarts = parkingStarts;
        this.hallVisits = hallVisits;
        this.hourlyOccupancy = hourlyOccupancy;
        this.averageInMinutes = averageInMinutes;
        this.averageOutMinutes = averageOutMinutes;
    }

    Map<String, Long> parkingStarts() {
        return parkingStarts;
    }

    Map<String, Long> hallVisits() {
        return hallVisits;
    }

    Map<Integer, Double> hourlyOccupancy() {
        return hourlyOccupancy;
    }

    double averageInMinutes() {
        return averageInMinutes;
    }

    double averageOutMinutes() {
        return averageOutMinutes;
    }

    static OccupancyReport calculate(ParkingDesk desk, LocalDate firstDay, LocalDate endDay, String zone) {
        var sessions = desk.service.database() == null ? desk.service.parkingSessions() : desk.service.database().history();
        return calculate(desk, firstDay, endDay, zone, sessions, desk.now());
    }

    static OccupancyReport calculate(ParkingDesk desk, LocalDate firstDay, LocalDate endDay, String zone,
                                     List<ParkingSession> sessions, Instant now) {
        Instant from = firstDay.atStartOfDay(UiText.ZONE).toInstant();
        Instant until = endDay.atStartOfDay(UiText.ZONE).toInstant();
        if (until.isAfter(now)) until = now;
        Map<String, Long> starts = new LinkedHashMap<>();
        Map<String, Long> halls = new LinkedHashMap<>();
        desk.hallCodes.forEach(hall -> halls.put(hall, 0L));
        desk.zoneHalls.keySet().stream().filter(z -> zone.isEmpty() || zone.equals(z))
                .forEach(z -> starts.put(z, 0L));
        long capacity = desk.spaces.stream().filter(s -> starts.containsKey(desk.zone(s.id()))).count();
        long[] occupiedMillis = new long[24];
        LongSummaryStatistics inbound = new LongSummaryStatistics();
        LongSummaryStatistics outbound = new LongSummaryStatistics();
        boolean hasOccupancy = false;

        for (var session : sessions) {
            String hall = session.request().destinationHallCode();
            if (hall != null && halls.containsKey(hall) && within(session.enteredAt(), from, until)) {
                halls.merge(hall, 1L, Long::sum);
            }
            var visits = session.occupancies();
            if (visits.isEmpty()) continue;
            if (starts.containsKey(desk.zone(visits.getFirst().spaceId())) && within(session.parkedAt(), from, until)) {
                inbound.accept(Duration.between(session.enteredAt(), session.parkedAt()).toMillis());
            }
            if (starts.containsKey(desk.zone(visits.getLast().spaceId())) && within(session.arrivedAtExit(), from, until)) {
                outbound.accept(Duration.between(session.leftSpaceAt(), session.arrivedAtExit()).toMillis());
            }
            for (var visit : visits) {
                String actualZone = desk.zone(visit.spaceId());
                if (!starts.containsKey(actualZone)) continue;
                if (within(visit.parkedAt(), from, until)) starts.merge(actualZone, 1L, Long::sum);
                Instant start = visit.parkedAt().isBefore(from) ? from : visit.parkedAt();
                Instant end = visit.leftAt() == null || visit.leftAt().isAfter(until) ? until : visit.leftAt();
                if (start.isBefore(end)) {
                    addByHour(occupiedMillis, start, end);
                    hasOccupancy = true;
                }
            }
        }
        Map<Integer, Double> hourly = new HashMap<>();
        if (hasOccupancy && capacity > 0) {
            long[] measuredMillis = new long[24];
            addByHour(measuredMillis, from, until);
            for (int hour = 0; hour < 24; hour++) {
                if (measuredMillis[hour] > 0) {
                    hourly.put(hour, 100d * occupiedMillis[hour] / measuredMillis[hour] / capacity);
                }
            }
        }
        return new OccupancyReport(starts, halls, hourly, minutes(inbound), minutes(outbound));
    }

    private static boolean within(Instant time, Instant start, Instant end) {
        return time != null && !time.isBefore(start) && time.isBefore(end);
    }

    /**
     * Splits a parking or observation interval across local hours of the day.
     *
     * @param totals the accumulated milliseconds for each local hour
     * @param start  the inclusive start of the interval
     * @param end    the exclusive end of the interval
     */
    private static void addByHour(long[] totals, Instant start, Instant end) {
        while (start.isBefore(end)) {
            var local = start.atZone(UiText.ZONE);
            Instant boundary = local.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant();
            Instant next = boundary.isBefore(end) ? boundary : end;
            totals[local.getHour()] += next.toEpochMilli() - start.toEpochMilli();
            start = next;
        }
    }

    private static double minutes(LongSummaryStatistics elapsed) {
        return elapsed.getCount() == 0 ? Double.NaN : elapsed.getAverage() / 60_000;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof OccupancyReport that)) return false;
        return Double.compare(averageInMinutes, that.averageInMinutes) == 0
                && Double.compare(averageOutMinutes, that.averageOutMinutes) == 0
                && Objects.equals(parkingStarts, that.parkingStarts)
                && Objects.equals(hallVisits, that.hallVisits)
                && Objects.equals(hourlyOccupancy, that.hourlyOccupancy);
    }

    @Override
    public int hashCode() {
        return Objects.hash(parkingStarts, hallVisits, hourlyOccupancy, averageInMinutes, averageOutMinutes);
    }

    @Override
    public String toString() {
        return "OccupancyReport[parkingStarts=" + parkingStarts + ", hourlyOccupancy=" + hourlyOccupancy
                + ", averageInMinutes=" + averageInMinutes + ", averageOutMinutes=" + averageOutMinutes + "]";
    }
}
