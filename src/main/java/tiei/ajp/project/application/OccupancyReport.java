/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.application;

import java.time.Duration;
import java.time.Instant;

import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingZone;

import java.util.List;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LongSummaryStatistics;
import java.util.Map;
import java.util.Objects;

/**
 * Calculates parking starts, travel times, and occupancy by reporting interval over a half-open interval using actual
 * parking spaces.
 */
public class OccupancyReport {
    private final Map<String, Long> parkingStarts;
    private final Map<String, Long> hallVisits;
    private final Map<Integer, Double> occupancy;
    private final double averageInMinutes;
    private final double averageOutMinutes;

    OccupancyReport(Map<String, Long> parkingStarts, Map<String, Long> hallVisits, Map<Integer, Double> occupancy,
                    double averageInMinutes, double averageOutMinutes) {
        this.parkingStarts = parkingStarts;
        this.hallVisits = hallVisits;
        this.occupancy = occupancy;
        this.averageInMinutes = averageInMinutes;
        this.averageOutMinutes = averageOutMinutes;
    }

    public Map<String, Long> parkingStarts() {
        return parkingStarts;
    }

    public Map<String, Long> hallVisits() {
        return hallVisits;
    }

    public Map<Integer, Double> occupancy() {
        return occupancy;
    }

    public double averageInMinutes() {
        return averageInMinutes;
    }

    public double averageOutMinutes() {
        return averageOutMinutes;
    }

    public static OccupancyReport calculate(ParkingLayout layout, ReportWindow window, String zone,
                                            List<ParkingSession> sessions, Instant now) {
        Instant from = window.from();
        Instant until = window.until();
        Instant eventUntil = now.isBefore(until) ? now.plusNanos(1) : until;
        if (until.isAfter(now)) until = now;
        Map<String, Long> starts = new LinkedHashMap<>();
        Map<String, Long> halls = new LinkedHashMap<>();
        layout.hallCodes().forEach(hall -> halls.put(hall, 0L));
        layout.zones().stream().map(ParkingZone::code).filter(z -> zone.isEmpty() || zone.equals(z))
                .forEach(z -> starts.put(z, 0L));
        long capacity = layout.spaces().stream().filter(s -> starts.containsKey(layout.positionOf(s.id()).zoneCode())).count();
        long[] occupiedMillis = new long[window.count()];
        LongSummaryStatistics inbound = new LongSummaryStatistics();
        LongSummaryStatistics outbound = new LongSummaryStatistics();
        boolean hasOccupancy = false;

        for (var session : sessions) {
            String hall = session.request().destinationHallCode();
            if (hall != null && halls.containsKey(hall) && within(session.enteredAt(), from, eventUntil)) {
                halls.merge(hall, 1L, Long::sum);
            }
            var visits = session.occupancies();
            if (visits.isEmpty()) continue;
            if (starts.containsKey(layout.positionOf(visits.getFirst().spaceId()).zoneCode()) && within(session.parkedAt(), from, eventUntil)) {
                inbound.accept(Duration.between(session.enteredAt(), session.parkedAt()).toMillis());
            }
            if (starts.containsKey(layout.positionOf(visits.getLast().spaceId()).zoneCode()) && within(session.arrivedAtExit(), from, eventUntil)) {
                outbound.accept(Duration.between(session.leftSpaceAt(), session.arrivedAtExit()).toMillis());
            }
            for (var visit : visits) {
                String actualZone = layout.positionOf(visit.spaceId()).zoneCode();
                if (!starts.containsKey(actualZone)) continue;
                if (within(visit.parkedAt(), from, eventUntil)) starts.merge(actualZone, 1L, Long::sum);
                Instant start = visit.parkedAt().isBefore(from) ? from : visit.parkedAt();
                Instant end = visit.leftAt() == null || visit.leftAt().isAfter(until) ? until : visit.leftAt();
                if (start.isBefore(end)) {
                    addOccupancy(window, occupiedMillis, start, end);
                    hasOccupancy = true;
                }
            }
        }
        Map<Integer, Double> hourly = new HashMap<>();
        if (hasOccupancy && capacity > 0) {
            for (int index = 0; index < occupiedMillis.length; index++) {
                long observed = Math.min(window.stepMillis(), until.toEpochMilli() - window.boundary(index).toEpochMilli());
                if (observed > 0) {
                    hourly.put(index, 100d * occupiedMillis[index] / observed / capacity);
                }
            }
        }
        return new OccupancyReport(starts, halls, hourly, minutes(inbound), minutes(outbound));
    }

    private static boolean within(Instant time, Instant start, Instant end) {
        return time != null && !time.isBefore(start) && time.isBefore(end);
    }

    /**
     * Splits a parking interval across consecutive reporting buckets.
     *
     * @param window the reporting interval and bucket width
     * @param totals the accumulated milliseconds for each local hour
     * @param start  the inclusive start of the interval
     * @param end    the exclusive end of the interval
     */
    private static void addOccupancy(ReportWindow window, long[] totals, Instant start, Instant end) {
        int index = window.index(start);
        while (start.isBefore(end)) {
            Instant boundary = window.boundary(index + 1);
            Instant next = boundary.isBefore(end) ? boundary : end;
            totals[index++] += next.toEpochMilli() - start.toEpochMilli();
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
                && Objects.equals(occupancy, that.occupancy);
    }

    @Override
    public int hashCode() {
        return Objects.hash(parkingStarts, hallVisits, occupancy, averageInMinutes, averageOutMinutes);
    }

    @Override
    public String toString() {
        return "OccupancyReport[parkingStarts=" + parkingStarts + ", occupancy=" + occupancy
                + ", averageInMinutes=" + averageInMinutes + ", averageOutMinutes=" + averageOutMinutes + "]";
    }
}
