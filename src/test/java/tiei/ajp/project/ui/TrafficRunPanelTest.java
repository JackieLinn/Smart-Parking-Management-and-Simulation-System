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
import tiei.ajp.project.model.PatrolOfficer;
import tiei.ajp.project.model.SpaceCategory;
import tiei.ajp.project.model.VehicleType;
import tiei.ajp.project.repository.InMemoryParkingSessionRepository;
import tiei.ajp.project.repository.InMemorySecurityIncidentRepository;
import tiei.ajp.project.service.ParkingService;
import tiei.ajp.project.simulation.TrafficSettings;
import tiei.ajp.project.utils.ParkingLayoutLoader;
import tiei.ajp.project.utils.ParkingPricingLoader;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.CardLayout;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static tiei.ajp.project.repository.ParkingFixtures.parking;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises the Swing simulation controls and the rows displayed while visits move through the run.
 */
public class TrafficRunPanelTest {
    @Test
    void startKeepsTheEventDispatchThreadResponsiveWhileTheServiceIsLocked() throws Exception {
        var desk = singleSpace();
        var started = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        var panel = new AtomicReference<TrafficRunPanel>();
        SwingUtilities.invokeAndWait(() -> panel.set(new TrafficRunPanel(desk, () -> {
            if (!desk.isTrafficRunning()) finished.countDown();
        }, TrafficRunPanelTest::settings)));
        synchronized (desk.service) {
            SwingUtilities.invokeLater(() -> {
                find(panel.get(), "traffic-start", JButton.class).doClick(0);
                started.countDown();
            });
            assertTrue(started.await(2, TimeUnit.SECONDS), "Start must not wait for the service on the Swing thread");
        }
        assertTrue(finished.await(5, TimeUnit.SECONDS));
        SwingUtilities.invokeAndWait(() -> panel.get().close());
    }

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
            assertEquals(UiText.value("user", tiei.ajp.project.model.UserType.OCCASIONAL), settled.getValueAt(0, 7));
            assertEquals(UiText.value("vehicle", VehicleType.CAR), settled.getValueAt(0, 8));
            assertEquals("H1", settled.getValueAt(0, 9));
            assertEquals(0, find(panel, "traffic-waiting", JTable.class).getRowCount());
            assertEquals(UiText.t("trafficRunPanel.simulationComplete"), find(panel, "traffic-status", JLabel.class).getText());
            assertEquals(UiText.t("trafficRunPanel.startNewRun"), find(panel, "traffic-start", JButton.class).getText());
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
            assertEquals(UiText.t("trafficRunPanel.simulationEndedWithVehiclesStillWaitingFor"), find(panel, "traffic-status", JLabel.class).getText());
        });
        assertTrue(desk.service.parkingSessions().isEmpty());
    }

    @Test
    void configuredBadgeProfileFlowsThroughTheUiAndParkingBackend() throws Exception {
        ParkingDesk desk = singleSpace();
        TrafficRunPanel panel = run(desk, TrafficRunPanelTest::badgeScenario);

        ParkingSession visit = desk.service.parkingSessions().getFirst();
        assertEquals(tiei.ajp.project.model.UserType.SUBSCRIBER, visit.userType());
        assertEquals("H1", visit.request().destinationHallCode());
        assertEquals(ParkingSession.Status.EXITED, visit.status());
        SwingUtilities.invokeAndWait(() -> {
            JTable settled = find(panel, "traffic-settled", JTable.class);
            assertEquals(UiText.value("user", tiei.ajp.project.model.UserType.SUBSCRIBER), settled.getValueAt(0, 7));
            assertEquals(UiText.value("vehicle", VehicleType.CAR), settled.getValueAt(0, 8));
            assertEquals("H1", settled.getValueAt(0, 9));
        });
    }

    @Test
    void fullCapacityTrafficRunsFromSwingAndDisplaysEverySettledVisit() throws Exception {
        var layout = ParkingLayoutLoader.loadDefault();
        TrafficSettings settings = fullCapacitySettings();
        List<PatrolOfficer> officers = java.util.stream.LongStream.rangeClosed(1, settings.patrolOfficerCount())
                .mapToObj(id -> new PatrolOfficer(id, "P%02d".formatted(id), "Patrol " + id)).toList();
        ParkingService service = new ParkingService(layout, new InMemoryParkingSessionRepository(),
                new InMemorySecurityIncidentRepository(), officers, java.time.Duration.ofMinutes(3),
                ParkingPricingLoader.loadDefault());
        AtomicInteger refreshesDuringTraffic = new AtomicInteger();
        TrafficRunPanel panel = run(new ParkingDesk(service, settings.timeScale()), () -> settings, 180,
                refreshesDuringTraffic);

        assertTrue(refreshesDuringTraffic.get() >= 2, "Both pages should refresh while traffic is running");
        assertEquals(4000, service.parkingSessions().size());
        assertTrue(service.parkingSessions().stream().allMatch(session ->
                session.status() == ParkingSession.Status.EXITED));
        SwingUtilities.invokeAndWait(() -> {
            JTable settled = find(panel, "traffic-settled", JTable.class);
            assertEquals(4000, settled.getRowCount());
            java.util.Set<String> users = new java.util.HashSet<>();
            java.util.Set<String> vehicles = new java.util.HashSet<>();
            for (int row = 0; row < settled.getRowCount(); row++) {
                users.add((String) settled.getValueAt(row, 7));
                vehicles.add((String) settled.getValueAt(row, 8));
            }
            assertEquals(java.util.EnumSet.allOf(tiei.ajp.project.model.UserType.class).stream()
                    .map(value -> UiText.value("user", value)).collect(java.util.stream.Collectors.toSet()), users);
            assertEquals(java.util.EnumSet.allOf(VehicleType.class).stream()
                    .map(value -> UiText.value("vehicle", value)).collect(java.util.stream.Collectors.toSet()), vehicles);
            assertEquals(0, find(panel, "traffic-waiting", JTable.class).getRowCount());
        });
    }

    private static TrafficRunPanel run(ParkingDesk desk) throws Exception {
        return run(desk, TrafficRunPanelTest::settings);
    }

    private static TrafficRunPanel run(ParkingDesk desk, java.util.function.Supplier<TrafficSettings> settings)
            throws Exception {
        return run(desk, settings, 5, null);
    }

    private static TrafficRunPanel run(ParkingDesk desk, java.util.function.Supplier<TrafficSettings> settings,
                                       int timeoutSeconds, AtomicInteger refreshesDuringTraffic) throws Exception {
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<TrafficRunPanel> panel = new AtomicReference<>();
        AtomicReference<Timer> refreshTimer = new AtomicReference<>();
        AtomicReference<Throwable> refreshError = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            panel.set(new TrafficRunPanel(desk, () -> {
                synchronized (desk.service) {
                    panel.get().refresh();
                }
                if (!desk.isTrafficRunning()) {
                    completed.countDown();
                }
            }, settings));
            JButton start = find(panel.get(), "traffic-start", JButton.class);
            start.doClick(0);
            assertFalse(start.isEnabled());
            assertTrue(desk.isTrafficRunning());
            if (refreshesDuringTraffic != null) {
                Overview overview = new Overview(desk, () -> {
                });
                CardLayout layout = new CardLayout();
                JPanel pages = new JPanel(layout);
                pages.add(overview, "overview");
                pages.add(panel.get(), "traffic");
                Timer timer = new Timer(50, event -> {
                    if (!desk.isTrafficRunning()) return;
                    try {
                        synchronized (desk.service) {
                            layout.next(pages);
                            if (overview.isVisible()) overview.refresh();
                            else panel.get().refresh();
                        }
                        refreshesDuringTraffic.incrementAndGet();
                    } catch (RuntimeException | AssertionError error) {
                        refreshError.set(error);
                        ((Timer) event.getSource()).stop();
                        completed.countDown();
                    }
                });
                refreshTimer.set(timer);
                timer.start();
            }
        });
        try {
            assertTrue(completed.await(timeoutSeconds, TimeUnit.SECONDS), "Simulation worker did not finish");
            assertNull(refreshError.get(), () -> "Page refresh failed: " + refreshError.get());
        } finally {
            SwingUtilities.invokeLater(() -> {
                if (refreshTimer.get() != null) refreshTimer.get().stop();
                panel.get().close();
            });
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

    private static TrafficSettings badgeScenario() {
        Properties main = new Properties();
        main.setProperty("scenario", "traffic/test.properties");
        main.setProperty("timeScale", "1000000");
        String settings = """
                traffic.vehicleCount=1
                traffic.randomSeed=7
                traffic.arrivalGap.minSeconds=1
                traffic.arrivalGap.maxSeconds=1
                traffic.stay.minMinutes=1
                traffic.stay.maxMinutes=1
                traffic.travelSeconds=1
                traffic.profileFile=traffic/test.json
                """;
        String profile = """
                {
                  "schemaVersion": 1,
                  "profiles": [{
                    "code": "subscriber",
                    "sharePercent": 100,
                    "platePrefix": "SUB",
                    "lengthMeters": 4.4,
                    "widthMeters": 1.8,
                    "heightMeters": 1.5,
                    "hall": "H1",
                    "departingFlight": null,
                    "arrivingFlight": null,
                    "airline": null,
                    "badge": "B1",
                    "minStayMinutes": 1,
                    "maxStayMinutes": 1,
                    "declaredStayMinutes": null,
                    "needsCharging": false,
                    "needsAccessibleSpace": false,
                    "verifiedAccessiblePermit": false
                  }],
                  "departures": {},
                  "arrivals": {},
                  "airlines": {},
                  "badges": [{
                    "code": "B1",
                    "userId": 101,
                    "displayName": "Demo subscriber",
                    "userType": "SUBSCRIBER"
                  }]
                }
                """;
        return TrafficSettings.fromScenario(main, resource -> {
            String content = switch (resource) {
                case "/traffic/test.properties" -> settings;
                case "/traffic/test.json" -> profile;
                default -> throw new IllegalArgumentException("Unexpected test resource " + resource);
            };
            return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
        });
    }

    private static TrafficSettings fullCapacitySettings() {
        Properties main = new Properties();
        main.setProperty("scenario", "traffic/full-capacity.properties");
        main.setProperty("timeScale", "20000000");
        return TrafficSettings.fromScenario(main, TrafficSettings.class::getResourceAsStream);
    }

    private static ParkingDesk singleSpace() {
        ParkingLayout layout = new ParkingLayout("TEST", "Test Airport", Map.of("H1", 1L),
                List.of(new ParkingZone(1, "A", List.of("H1"))), List.of(new ParkingAisle(1, 1, "A-01-01")),
                List.of(new ParkingSpace(1, "A-01-001", 1L, SpaceCategory.GENERAL_USE, VehicleType.CAR, false, false)),
                Map.of("A", new ParkingLayout.ZoneGeometry(20, 20, 10, 0)),
                Map.of("G1", new ParkingLayout.Gate(1, "front", "A", 0)),
                Map.of(1L, new ParkingLayout.Position("A", "A-01", 1, 10, 10)), 0, 0);
        return new ParkingDesk(parking(layout, new InMemoryParkingSessionRepository()), 60);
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
