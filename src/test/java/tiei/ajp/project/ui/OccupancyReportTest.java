/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import java.io.BufferedReader;
import java.io.StringReader;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class OccupancyReportTest {
    @Test
    void countsPhysicalParkingAcrossZonesAndSplitsHoursAtMidnight() throws Exception {
        var desk = ParkingDesk.read(new BufferedReader(new StringReader("""
                ZONE,A,1,H1,1,1,1,1,1,1
                ZONE,B,1,H2,1,1,1,1,1,1
                RANGE,1,1,CAR,0,0
                """)), "test");
        var day = LocalDate.of(2024, 1, 2);
        var midnight = day.atStartOfDay(UiText.ZONE).toInstant();
        long id = desk.service.reserveSpace("TEST-A", midnight.minusSeconds(2400));
        desk.service.confirmEntry(id, midnight.minusSeconds(2100));
        desk.service.confirmParking(id, 2, midnight.minusSeconds(1800));
        desk.service.confirmSpaceDeparture(id, midnight.plusSeconds(1800));
        desk.service.confirmParking(id, 1, midnight.plusSeconds(2400));
        desk.service.confirmSpaceDeparture(id, midnight.plusSeconds(3300));
        desk.service.confirmExitArrival(id, midnight.plusSeconds(3480));

        var before = OccupancyReport.calculate(desk, day.minusDays(1), day, "B");
        assertEquals(1L, before.parkingStarts().get("B"));
        assertEquals(50, before.hourlyOccupancy().get(23), 0.00001);
        assertEquals(5, before.averageInMinutes());
        var result = OccupancyReport.calculate(desk, day, day.plusDays(1), "");
        assertEquals(1L, result.parkingStarts().get("A"));
        assertEquals(0L, result.parkingStarts().get("B"));
        assertEquals(37.5, result.hourlyOccupancy().get(0), 0.00001);
        assertEquals(3, result.averageOutMinutes());
        assertTrue(Double.isNaN(result.averageInMinutes()));
    }
}
