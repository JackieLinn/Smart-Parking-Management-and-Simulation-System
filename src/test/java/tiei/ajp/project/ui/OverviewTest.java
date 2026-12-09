/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

public class OverviewTest {
    private static ParkingDesk layout() throws IOException {
        String csv = """
                ZONE,A,2,H1/H2,1,2,3,4,5,6
                ZONE,B,1,H3,3,4,1,2,5,6
                RANGE,1,4,CAR,0,0
                """;
        return ParkingDesk.read(new BufferedReader(new StringReader(csv)), "test.csv");
    }

    @Test
    void wrongParkingPreservesBothVehiclesAndCountsEachSpaceOnce() throws IOException {
        ParkingDesk desk = layout();
        Instant at = desk.now();
        long first = desk.service.reserveSpace("FIRST", at);
        long second = desk.service.reserveSpace("SECOND", at);
        desk.service.confirmEntry(first, at);
        long wrongSpace = desk.sessions.findById(second).orElseThrow().spaceId();
        desk.service.confirmParking(first, wrongSpace, at);

        OverviewData data = OverviewData.read(desk);
        var occupied = data.spaces().stream().filter(s -> s.spot().id() == wrongSpace).findFirst().orElseThrow();
        assertEquals(OverviewData.Status.WRONG, occupied.status());
        assertEquals("FIRST", occupied.actual().plate());
        assertEquals("SECOND", occupied.assigned().plate());
        assertEquals(1, data.spaces().stream().filter(s -> s.status() == OverviewData.Status.RESERVED).count());
        assertEquals(10, data.spaces().stream().filter(s -> s.status() == OverviewData.Status.FREE).count());
        assertEquals(1, data.incidents().size());
        desk.service.confirmSpaceDeparture(first, at);
        var released = OverviewData.read(desk).spaces().stream().filter(s -> s.spot().id() == wrongSpace)
                .findFirst().orElseThrow();
        assertEquals(OverviewData.Status.RESERVED, released.status());
    }

    @Test
    void drilldownKeepsItsLaneWhileServiceActionsUpdateTheMap() throws Exception {
        ParkingDesk desk = layout();
        Instant now = desk.now();
        Instant older = now.minus(LaneTraffic.LONG_APPROACH);
        long first = desk.service.reserveSpace("FIRST", older);
        long second = desk.service.reserveSpace("SECOND", now);
        desk.service.confirmEntry(first, older);
        desk.service.confirmEntry(second, now);
        SwingUtilities.invokeAndWait(() -> {
            var overview = new Overview(desk, () -> {
            });
            overview.refresh();
            var mix = (JComponent) component(overview, "space-mix");
            assertTrue(mix.getAccessibleContext().getAccessibleName().contains("总车位 12"));
            button(overview, "airport-zone-A").doClick(0);
            assertTrue(button(overview, "zone-load-A").isSelected());
            assertTrue(mix.getAccessibleContext().getAccessibleName().contains("总车位 8"));
            JButton lane = button(overview, "zone-lane-01");
            assertTrue(lane.getToolTipText().contains("可能拥堵"));
            lane.doClick(0);
            JLabel title = (JLabel) component(overview, "map-view-title");
            assertEquals("A 区 · 01 通道", title.getText());

            desk.service.confirmParking(first, desk.sessions.findById(first).orElseThrow().spaceId(), now);
            overview.refresh();
            assertEquals("A 区 · 01 通道", title.getText());
            assertTrue(mix.getAccessibleContext().getAccessibleName().contains("实占 1"));
            button(overview, "map-back").doClick(0);
            assertEquals("A 区 · 通道地图", title.getText());
            assertTrue(button(overview, "zone-lane-01").getToolTipText().contains("正常"));
            button(overview, "map-back").doClick(0);
            assertEquals("机场布局示意", title.getText());
        });
    }

    private static JButton button(Container root, String name) {
        return (JButton) component(root, name);
    }

    private static Component component(Container root, String name) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName())) return child;
            if (child instanceof Container nested) {
                Component match = component(nested, name);
                if (match != null) return match;
            }
        }
        return null;
    }
}
