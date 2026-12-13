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
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import tiei.ajp.project.device.DeviceAlert;
import tiei.ajp.project.device.ParkingDeviceController;
import tiei.ajp.project.device.SpaceDevice;
import tiei.ajp.project.model.SecurityIncident;
import tiei.ajp.project.model.ZoneOccupancyAlert;
import tiei.ajp.project.ui.ConsoleAlerts.Type;
import tiei.ajp.project.model.PatrolAlert;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.utils.ParkingLayoutLoader;

import static org.junit.jupiter.api.Assertions.*;
import static tiei.ajp.project.repository.ParkingFixtures.parking;

/**
 * Checks dashboard snapshots, alert counts and parking map interactions.
 */
public class OverviewTest {
    @Test
    void mapOrbitStaysAboveGroundAndZonesRemainClickable() throws Exception {
        var camera = new AirportCamera(-30, -30, 640, 372, 60);
        var initialView = camera.ground(700, 330);
        camera.orbit(200, 1_000, 700, 330);
        assertEquals(Math.sin(Math.toRadians(15)), camera.upFacing(), 1e-9);
        assertTrue(camera.ground(700, 330).getDeterminant() > 0);
        var ground = camera.point(100, 100, 0, 700, 330);
        var roof = camera.point(100, 100, 60, 700, 330);
        assertEquals(ground.getX(), roof.getX(), 1e-9);
        assertTrue(roof.getY() < ground.getY());
        camera.orbit(200, -1_000, 700, 330);
        assertEquals(1, camera.upFacing(), 1e-9);
        camera.reset();
        assertEquals(initialView, camera.ground(700, 330));

        SwingUtilities.invokeAndWait(() -> {
            var selected = new AtomicReference<String>();
            var map = new AirportMap(List.of("H1"), Map.of("A", List.of("H1")), selected::set);
            map.setSize(700, 330);
            map.doLayout();
            var zone = button(map, "airport-zone-A");
            var initialBounds = zone.getBounds();
            map.dispatchEvent(new MouseEvent(map, MouseEvent.MOUSE_PRESSED, 0, InputEvent.BUTTON1_DOWN_MASK,
                    250, 180, 1, false, MouseEvent.BUTTON1));
            map.dispatchEvent(new MouseEvent(map, MouseEvent.MOUSE_DRAGGED, 0, InputEvent.BUTTON1_DOWN_MASK,
                    450, -500, 0, false, MouseEvent.NOBUTTON));
            map.dispatchEvent(new MouseEvent(map, MouseEvent.MOUSE_RELEASED, 0, 0,
                    450, -500, 1, false, MouseEvent.BUTTON1));
            assertNotEquals(initialBounds, zone.getBounds());
            assertFalse(zone.getBounds().isEmpty());
            zone.doClick(0);
            assertEquals("A", selected.get());
        });
    }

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
        assertTrue(disabled.alerts().rows().getFirst().active());

        desk.devices.reportSpaceSelfTest(1, Set.of(), at.plusSeconds(1));
        OverviewData restored = OverviewData.read(desk);
        assertEquals(at.plusSeconds(1), restored.alerts().rows().getFirst().resolvedAt());
        assertEquals(OverviewData.Status.DISABLED, restored.spaces().getFirst().status());

        desk.setSpaceEnabled(1, true);
        assertEquals(OverviewData.Status.FREE, OverviewData.read(desk).spaces().getFirst().status());
    }

    @Test
    void currentAlertTotalsIncludePendingReviewsAndExcludeResolvedAlerts() throws Exception {
        ParkingDesk desk = ParkingDeskTest.smallLayout(1, 1);
        Instant at = desk.now();
        var review = new SecurityIncident(1, 1, 1, 2, at);
        review.requestReview();
        review.close(false, at);
        var closed = new SecurityIncident(2, 2, 1, 2, at);
        closed.close(true, at);
        var warning = new ZoneOccupancyAlert("A", 9, 10, at, null);
        var fault = new DeviceAlert(DeviceAlert.Type.DEVICE_FAULT, 1, null, SpaceDevice.Component.CAMERA, at);
        var entry = new DeviceAlert(DeviceAlert.Type.ENTRY_TRAVEL_TIMEOUT, 1, 1L, null, at);
        var exit = new DeviceAlert(DeviceAlert.Type.EXIT_TRAVEL_TIMEOUT, 1, 1L, null, at);
        entry.resolve(at);
        var overstay = new PatrolAlert(new PatrolAlert.Key(PatrolAlert.Type.PARKING_OVERSTAY, null, 1L, 1L, at),
                null, new PatrolAlert.Report(1, "Checked", at));

        SwingUtilities.invokeAndWait(() -> {
            var overview = new Overview(desk, () -> {});
            var initial = OverviewData.read(desk);
            var snapshot = ConsoleAlerts.capture(List.of(review, closed), List.of(warning, warning.resolve(at)),
                    List.of(warning), List.of(fault, entry, exit), List.of(overstay),
                    space -> desk.space(space).code(), session -> "TEST");
            overview.update(new OverviewData(initial.spaces(), List.of(), initial.zoneOccupancy(), snapshot, at));
            assertEquals("6", ((JLabel) component(overview, "overview-active-alerts")).getText());
            for (String type : List.of("wrongParking", "occupancyWarning", "allocationPause", "deviceFault",
                    "exitTimeout", "parkingOverstay")) {
                assertEquals("1", ((JLabel) component(overview, "overview-alert-count-" + type)).getText(), type);
            }
            assertEquals("0", ((JLabel) component(overview, "overview-alert-count-entryTimeout")).getText());
        });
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
        assertEquals(1, data.alerts().count(Type.WRONG_PARKING));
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

    @Test
    void blockShowsTenSpacesPerRowAndKeepsTheAislesBetweenOpposingRows() throws Exception {
        var layout = ParkingLayoutLoader.loadResource("data/parking-layout-12000.json");
        var desk = new ParkingDesk(parking(layout, new InMemoryParkingSessionRepository()), 60);
        SwingUtilities.invokeAndWait(() -> {
            var overview = new Overview(desk, () -> {});
            overview.refresh();
            var blocks = (JComboBox<?>) component(overview, "block-filter");
            button(overview, "open-block-layout").doClick(0);
            assertEquals("A-01", blocks.getSelectedItem());
            var map = (JComponent) component(overview, "spot-map");
            assertTrue(overview.getScrollableTracksViewportHeight());
            var scrolling = (JScrollPane) component(overview, "slot-scroll");
            assertEquals(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER, scrolling.getHorizontalScrollBarPolicy());
            assertEquals(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER, scrolling.getVerticalScrollBarPolicy());
            for (var size : List.of(new Dimension(1280, 740), new Dimension(812, 465))) {
                overview.setSize(size);
                overview.doLayout();
                scrolling.getParent().doLayout();
                scrolling.doLayout();
                scrolling.getViewport().doLayout();
                assertEquals(scrolling.getViewport().getExtentSize(), map.getSize());
                var visible = new Rectangle(map.getSize());
                for (int i = 0; i < 100; i++) {
                    Rectangle cell = cellBounds(map, i);
                    assertTrue(visible.contains(cell), "Clipped space " + (i + 1) + " at " + size);
                    assertTrue(slot(map, cell.x + cell.width / 2, cell.y + cell.height / 2)
                            .contains("A-01-%03d".formatted(i + 1)));
                    if (i % 10 != 0) assertEquals(cellBounds(map, i - 1).y, cell.y);
                }
                int aisleGap = cellBounds(map, 10).y - cellBounds(map, 0).y;
                int backToBackGap = cellBounds(map, 20).y - cellBounds(map, 10).y;
                assertTrue(aisleGap > backToBackGap);
                for (int i = 0; i < 90; i += 10) {
                    assertEquals(i % 20 == 0 ? aisleGap : backToBackGap,
                            cellBounds(map, i + 10).y - cellBounds(map, i).y);
                }
            }
            var zonePicker = (JComboBox<?>) component(overview, "block-zone-filter");
            var aislePicker = (JComboBox<?>) component(overview, "lane-filter");
            assertTrue(zonePicker.isVisible());
            assertEquals(3, zonePicker.getItemCount());
            int groupCount = 0;
            for (String zone : List.of("A", "B", "C")) {
                zonePicker.setSelectedItem(zone);
                assertTrue(overview.getScrollableTracksViewportHeight());
                assertEquals(zone + "-01", blocks.getSelectedItem());
                assertEquals(0, aislePicker.getSelectedIndex());
                groupCount += blocks.getItemCount() - 1;
                blocks.setSelectedIndex(blocks.getItemCount() - 1);
                String lastBlock = (String) blocks.getSelectedItem();
                assertTrue(lastBlock.startsWith(zone + "-"));
                aislePicker.setSelectedIndex(1);
                assertTrue(aislePicker.getSelectedItem().toString().startsWith(lastBlock + "-"));
                overview.refresh();
                assertEquals(zone, zonePicker.getSelectedItem());
                assertEquals(lastBlock, blocks.getSelectedItem());
                assertEquals(1, aislePicker.getSelectedIndex());
            }
            assertEquals(120, groupCount);
            button(overview, "block-view-back").doClick(0);
            assertEquals(0, blocks.getSelectedIndex());
            assertFalse(overview.getScrollableTracksViewportHeight());
            assertFalse(zonePicker.isVisible());
        });
    }

    private static Rectangle cellBounds(JComponent map, int index) {
        try {
            var method = map.getClass().getDeclaredMethod("cellBounds", int.class);
            method.setAccessible(true);
            return (Rectangle) method.invoke(map, index);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static String slot(JComponent map, int x, int y) {
        return map.getToolTipText(new MouseEvent(map, MouseEvent.MOUSE_MOVED, 0, 0, x, y, 0, false));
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
