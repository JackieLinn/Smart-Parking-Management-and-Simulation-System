/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.time.LocalDate;
import tiei.ajp.project.application.OccupancyReport;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies occupancy, terminal traffic and travel metrics derived from parking visits.
 */
public class OccupancyReportTest {
    @Test
    void countsPhysicalParkingAcrossZonesAndSplitsHoursAtMidnight() {
        var desk = ParkingDeskTest.smallLayout(1, 1);
        var day = LocalDate.of(2024, 1, 2);
        var midnight = day.atStartOfDay(UiText.ZONE).toInstant();
        long id = desk.service.reserveSpace("TEST-A", midnight.minusSeconds(2400));
        desk.service.confirmEntry(id, midnight.minusSeconds(2100));
        desk.service.confirmParking(id, 2, midnight.minusSeconds(1800));
        desk.service.confirmSpaceDeparture(id, midnight.plusSeconds(1800));
        desk.service.confirmParking(id, 1, midnight.plusSeconds(2400));
        desk.service.confirmSpaceDeparture(id, midnight.plusSeconds(3300));
        desk.service.confirmExitArrival(id, midnight.plusSeconds(3480));

        var before = report(desk, day.minusDays(1), "B");
        assertEquals(1L, before.parkingStarts().get("B"));
        assertEquals(50, before.occupancy().get(23), 0.00001);
        assertEquals(5, before.averageInMinutes());
        var result = report(desk, day, "");
        assertEquals(1L, result.parkingStarts().get("A"));
        assertEquals(0L, result.parkingStarts().get("B"));
        assertEquals(37.5, result.occupancy().get(0), 0.00001);
        assertEquals(3, result.averageOutMinutes());
        assertTrue(Double.isNaN(result.averageInMinutes()));
    }

    @Test
    void measuresConsecutiveMinuteAndDayBuckets() {
        var desk = ParkingDeskTest.smallLayout(1, 1);
        var day = LocalDate.of(2024, 1, 1);
        var at = day.atStartOfDay(UiText.ZONE).toInstant();
        long id = desk.service.reserveSpace("INTERVAL", at);
        desk.service.confirmEntry(id, at);
        desk.service.confirmParking(id, 1, at.plusSeconds(30));
        desk.service.confirmSpaceDeparture(id, at.plusSeconds(90));

        var readings = desk.reports.parking(null, at.plusSeconds(604_800));
        var hour = ReportPeriod.HOUR.window(day, 0, at, readings.through());
        var hourly = desk.reports.occupancy(hour.interval(), "A", readings);
        assertEquals(60, hour.count());
        assertEquals(50, hourly.occupancy().get(0), 0.00001);
        assertEquals(50, hourly.occupancy().get(1), 0.00001);
        assertEquals(0, hourly.occupancy().get(2), 0.00001);

        var week = ReportPeriod.WEEK.window(day.plusDays(4), 0, at, readings.through());
        var weekly = desk.reports.occupancy(week.interval(), "A", readings);
        assertEquals(7, week.count());
        assertEquals(100d / 1440, weekly.occupancy().get(0), 0.00001);
        assertEquals(0, weekly.occupancy().get(1), 0.00001);
    }

    private static OccupancyReport report(ParkingDesk desk, LocalDate day, String zone) {
        var window = ReportPeriod.DAY.window(day, 0, desk.now(), desk.now());
        return desk.reports.occupancy(window.interval(), zone, desk.reports.parking(null, desk.now()));
    }
}
