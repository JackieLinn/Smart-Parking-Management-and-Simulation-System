/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.ui;

import org.junit.jupiter.api.Test;
import tiei.ajp.project.model.ParkingAisle;
import tiei.ajp.project.model.ParkingLayout;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.ParkingSpace;
import tiei.ajp.project.model.ParkingZone;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.simulation.TrafficSettings;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

public class TrafficRunPanelTest {
    @Test
    void startRunsTrafficInTheBackgroundAndShowsSettledCharges() throws Exception {
        ParkingDesk desk = singleSpace();
        TrafficRunPanel panel = run(desk);

        assertEquals(2, desk.service.parkingSessions().size());
        assertTrue(desk.service.parkingSessions().stream().allMatch(session ->
                session.status() == ParkingSession.Status.EXITED));
        assertTrue(desk.service.entryQueueRequests().getLast().assignedAt()
                .isAfter(desk.service.entryQueueRequests().getLast().requestedAt()));

        SwingUtilities.invokeAndWait(() -> {
            JTable settled = find(panel, "traffic-settled", JTable.class);
            assertEquals(2, settled.getRowCount());
            assertEquals("SIM-2", settled.getValueAt(0, 0));
            assertEquals("¥2.00", settled.getValueAt(0, 4));
            assertEquals(0, find(panel, "traffic-waiting", JTable.class).getRowCount());
            assertEquals("本轮仿真已完成", find(panel, "traffic-status", JLabel.class).getText());
            assertEquals("开始新一轮", find(panel, "traffic-start", JButton.class).getText());
            assertFalse(desk.isTrafficRunning());
            assertTrue(desk.usesSimulationTime());
        });
    }

    @Test
    void blockedRunShowsWaitingVehiclesAndNoBills() throws Exception {
        ParkingDesk desk = singleSpace();
        desk.service.setSpaceUnavailable(1, true, desk.now());
        TrafficRunPanel panel = run(desk);

        SwingUtilities.invokeAndWait(() -> {
            JTable waiting = find(panel, "traffic-waiting", JTable.class);
            assertEquals(2, waiting.getRowCount());
            assertEquals("SIM-1", waiting.getValueAt(0, 0));
            assertEquals("G1", waiting.getValueAt(0, 1));
            assertEquals("H1", waiting.getValueAt(0, 2));
            assertEquals(0, find(panel, "traffic-settled", JTable.class).getRowCount());
            assertEquals("仿真结束，仍有车辆等待空位", find(panel, "traffic-status", JLabel.class).getText());
        });
        assertTrue(desk.service.parkingSessions().isEmpty());
    }

    private static TrafficRunPanel run(ParkingDesk desk) throws Exception {
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<TrafficRunPanel> panel = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            panel.set(new TrafficRunPanel(desk, () -> {
                synchronized (desk.service) {
                    panel.get().refresh();
                }
                if (!desk.isTrafficRunning()) {
                    completed.countDown();
                }
            }, TrafficRunPanelTest::settings));
            JButton start = find(panel.get(), "traffic-start", JButton.class);
            start.doClick(0);
            assertFalse(start.isEnabled());
            assertTrue(desk.isTrafficRunning());
        });
        try {
            assertTrue(completed.await(5, TimeUnit.SECONDS), "Simulation worker did not finish");
        } finally {
            SwingUtilities.invokeAndWait(panel.get()::close);
        }
        return panel.get();
    }

    private static TrafficSettings settings() {
        Properties settings = new Properties();
        settings.setProperty("timeScale", "1000000");
        settings.setProperty("traffic.vehicleCount", "2");
        settings.setProperty("traffic.randomSeed", "42");
        settings.setProperty("traffic.arrivalGap.minSeconds", "1");
        settings.setProperty("traffic.arrivalGap.maxSeconds", "1");
        settings.setProperty("traffic.stay.minMinutes", "1");
        settings.setProperty("traffic.stay.maxMinutes", "1");
        settings.setProperty("traffic.travelSeconds", "1");
        return TrafficSettings.from(settings);
    }

    private static ParkingDesk singleSpace() {
        ParkingLayout layout = new ParkingLayout("TEST", "Test Airport", Map.of("H1", 1L),
                List.of(new ParkingZone(1, "A", List.of("H1"))), List.of(new ParkingAisle(1, 1, "A-01-01")),
                List.of(new ParkingSpace(1, "A-01-001", 1L, SpaceCategory.GENERAL_USE, VehicleType.CAR, false, false)),
                Map.of("A", new ParkingLayout.ZoneGeometry(20, 20, 10, 0)),
                Map.of("G1", new ParkingLayout.Gate(1, "front", "A", 0)),
                Map.of(1L, new ParkingLayout.Position("A", "A-01", 1, 10, 10)), 0, 0);
        return new ParkingDesk(new ParkingService(layout, new InMemoryParkingSessionRepository()));
    }

    private static <T extends Component> T find(Container root, String name, Class<T> type) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName())) {
                return type.cast(child);
            }
            if (child instanceof Container nested) {
                T match = find(nested, name, type);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }
}
