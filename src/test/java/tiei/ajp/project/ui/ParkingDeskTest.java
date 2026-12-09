/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import org.junit.jupiter.api.Test;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.VehicleType;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that CSV loading, the map, and the parking service interpret the same space codes consistently.
 */
public class ParkingDeskTest {
    private static final String ZONE = "ZONE,北-区,2,H3/H4,100,100,50,50,200,200\n";

    @Test
    void expandsRangesIntoNativeSpacesAndKeepsLocationsIndependentOfCodePunctuation() throws IOException {
        ParkingDesk desk = load(ZONE + """
                RANGE,2,5,CAR,2,3
                RANGE,6,6,MOTORCYCLE,0,0
                RANGE,7,7,EMPLOYEE,1,1
                RANGE,8,8,AIRLINE,0,0
                RANGE,9,9,UTILITY,0,0
                RANGE,10,10,LONG_STAY,0,0
                """);
        assertEquals(18, desk.spaces.size());
        assertEquals(List.of("H3", "H4"), desk.zoneHalls.get("北-区"));
        assertEquals("北-区", desk.zone(10));
        assertEquals("02", desk.lane(10));
        assertEquals("北-区-02-002", desk.space(10).code());
        assertSame(desk.spaces.get(9), desk.space(10));
        assertTrue(desk.space(1).hasCharger());
        assertFalse(desk.space(2).hasCharger());
        assertTrue(desk.space(3).hasCharger());
        assertTrue(desk.space(4).accessible());
        assertEquals(VehicleType.MOTORCYCLE, desk.space(5).vehicleType());
        assertEquals(SpaceCategory.AIRPORT_EMPLOYEE, desk.space(6).category());
        assertTrue(desk.space(6).accessible());
        assertEquals(SpaceCategory.AIRLINE_STAFF, desk.space(7).category());
        assertEquals(SpaceCategory.COMMERCIAL, desk.space(8).category());
        assertEquals(VehicleType.LARGE_VEHICLE, desk.space(8).vehicleType());
        assertEquals(SpaceCategory.LONG_TERM, desk.space(9).category());
        assertThrows(IllegalArgumentException.class, () -> desk.space(Long.MAX_VALUE));
    }

    @Test
    void reservationAndPatrolAssignmentUseTheConfiguredInventory() throws IOException {
        ParkingDesk desk = load(ZONE + "RANGE,8,8,CAR,0,0");
        Instant now = desk.now();
        long sessionId = desk.service.reserveSpace("TEST-1", now);
        assertEquals(1, desk.sessions.findById(sessionId).orElseThrow().spaceId());
        desk.service.confirmEntry(sessionId, now);
        desk.service.confirmParking(sessionId, 2, now.plusSeconds(1));
        SecurityIncident incident = desk.service.securityIncidents().getFirst();
        assertEquals(SecurityIncident.Status.ASSIGNED, incident.status());
        assertEquals("北-区-02-008", desk.space(incident.lastWrongSpaceId()).code());
    }

    @Test
    void rejectsAmbiguousRangesAndInvalidLayoutRowsWithTheirLineNumber() {
        String ranges = "RANGE,3,4,CAR,0,0\n";
        for (String invalid : List.of("RANGE,2,3,CAR,0,0", "RANGE,5,5,UTILITY,0,1",
                "RANGE,5,1000,CAR,0,0", "RANGE,0,1,CAR,0,0", "RANGE,5,5,UNKNOWN,0,0",
                "ZONE,Z,1,H2/H2,1,1,1,1,1,1", "ZONE,Z,1,H1,1,1,1,-1,1,1", ZONE)) {
            IOException error = assertThrows(IOException.class, () -> load(ZONE + ranges + invalid));
            assertTrue(error.getMessage().contains("test.csv 第 3 行"), error::getMessage);
        }
        assertThrows(IOException.class, () -> load(ZONE));
        assertThrows(IOException.class, () -> load(ranges));
    }

    private static ParkingDesk load(String csv) throws IOException {
        return ParkingDesk.read(new BufferedReader(new StringReader(csv)), "test.csv");
    }
}
