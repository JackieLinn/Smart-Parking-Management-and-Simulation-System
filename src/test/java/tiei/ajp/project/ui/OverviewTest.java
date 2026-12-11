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
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import tiei.ajp.project.device.DeviceAlert;
import tiei.ajp.project.device.ParkingDeviceController;
import tiei.ajp.project.device.SpaceDevice;

import static org.junit.jupiter.api.Assertions.*;

public class OverviewTest {
    @Test
    void readingDeviceAlertsOnTheSwingThreadDoesNotWaitForTheControllerLock() throws Exception {
        ParkingDesk desk = ParkingDeskTest.smallLayout(1, 1);
        ParkingDeviceController controller = new ParkingDeviceController(desk.service, desk.service.parkingLayout());
        controller.connectSpace(1, enabled -> {
        });
        controller.reportSpaceSelfTest(1, Set.of(SpaceDevice.Component.CAMERA), desk.now());

        CountDownLatch controllerLocked = new CountDownLatch(1);
        CountDownLatch releaseController = new CountDownLatch(1);
        Thread worker = Thread.startVirtualThread(() -> {
            synchronized (controller) {
                controllerLocked.countDown();
                try {
                    releaseController.await();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        try {
            assertTrue(controllerLocked.await(5, TimeUnit.SECONDS));
            FutureTask<DeviceAlert.Type> read = new FutureTask<>(() -> {
                synchronized (desk.service) {
                    return controller.alerts().getFirst().type();
                }
            });
            SwingUtilities.invokeLater(read);
            assertEquals(DeviceAlert.Type.DEVICE_FAULT, read.get(5, TimeUnit.SECONDS));
        } finally {
            releaseController.countDown();
            worker.join();
        }
    }

    @Test
    void snapshotShowsDisabledSpacesAndDeviceFaultLifecycle() {
        ParkingDesk desk = ParkingDeskTest.smallLayout(1, 1);
        Instant at = desk.now();
        desk.setSpaceEnabled(1, false);
        desk.devices.reportSpaceSelfTest(1, Set.of(SpaceDevice.Component.CAMERA), at);

        OverviewData disabled = OverviewData.read(desk);
        assertEquals(OverviewData.Status.DISABLED, disabled.spaces().getFirst().status());
        assertTrue(disabled.deviceAlerts().getFirst().active());

        desk.devices.reportSpaceSelfTest(1, Set.of(), at.plusSeconds(1));
        OverviewData restored = OverviewData.read(desk);
        assertTrue(restored.deviceAlerts().getFirst().resolvedAt().equals(at.plusSeconds(1)));
        assertEquals(OverviewData.Status.DISABLED, restored.spaces().getFirst().status());

        desk.setSpaceEnabled(1, true);
        assertEquals(OverviewData.Status.FREE, OverviewData.read(desk).spaces().getFirst().status());
    }

    @Test
    void wrongParkingPreservesBothVehiclesAndCountsEachSpaceOnce() {
        ParkingDesk desk = ParkingDeskTest.smallLayout(2, 4);
        Instant at = desk.now();
        long first = desk.service.reserveSpace("FIRST", at);
        long second = desk.service.reserveSpace("SECOND", at);
        desk.service.confirmEntry(first, at);
        long wrongSpace = desk.service.findSession(second).spaceId();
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
        ParkingDesk desk = ParkingDeskTest.smallLayout(2, 4);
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
            assertTrue(mix.getAccessibleContext().getAccessibleName().contains(UiText.t("spaceMixChart.totalSpaces") + "12"));
            JComboBox<?> blocks = (JComboBox<?>) component(overview, "block-filter");
            assertEquals("A-02", blocks.getItemAt(2));
            blocks.setSelectedItem("A-02");
            JComboBox<?> lanes = (JComboBox<?>) component(overview, "lane-filter");
            assertEquals(2, lanes.getItemCount());
            assertEquals("A-02-01", lanes.getItemAt(1));
            button(overview, "airport-zone-A").doClick(0);
            assertTrue(button(overview, "zone-load-A").isSelected());
            assertTrue(mix.getAccessibleContext().getAccessibleName().contains(UiText.t("spaceMixChart.totalSpaces") + "8"));
            JButton lane = button(overview, "zone-lane-A-01-01");
            assertTrue(lane.getToolTipText().contains(UiText.t("laneTraffic.possibleCongestion")));
            lane.doClick(0);
            JLabel title = (JLabel) component(overview, "map-view-title");
            assertEquals("A" + UiText.t("overview.zone") + "A-01-01" + UiText.t("overview.aisle"), title.getText());

            desk.service.confirmParking(first, desk.service.findSession(first).spaceId(), now);
            overview.refresh();
            assertEquals("A" + UiText.t("overview.zone") + "A-01-01" + UiText.t("overview.aisle"), title.getText());
            assertTrue(mix.getAccessibleContext().getAccessibleName().contains(UiText.t("spaceMixChart.occupied") + " 1"));
            button(overview, "map-back").doClick(0);
            assertEquals("A" + UiText.t("overview.zoneAisleMap"), title.getText());
            assertTrue(button(overview, "zone-lane-A-01-01").getToolTipText().contains(UiText.t("laneTraffic.normal")));
            button(overview, "map-back").doClick(0);
            assertEquals(UiText.t("airportMap.airportLayout"), title.getText());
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
